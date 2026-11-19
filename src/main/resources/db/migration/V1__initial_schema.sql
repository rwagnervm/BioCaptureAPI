-- =============================================================================
-- BioCaptureAPI - Schema completo (PostgreSQL + pgvector)
--
-- Migration única e idempotente: pode ser aplicada num banco vazio ou num banco
-- que já tenha parte do schema (baseline na versão 0), sem perder dados.
-- `database.sql` na raiz do projeto é uma cópia deste arquivo para uso manual.
-- =============================================================================

-- 1. Extensões
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. Pessoas
CREATE TABLE IF NOT EXISTS people (
    id BIGSERIAL PRIMARY KEY,
    public_identifier VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Impressões digitais: posições
CREATE TABLE IF NOT EXISTS fingerprint_position (
    id SMALLINT PRIMARY KEY,
    description VARCHAR(100) NOT NULL UNIQUE
);

INSERT INTO fingerprint_position (id, description) VALUES
    (0, 'Polegar Direito'),
    (1, 'Indicador Direito'),
    (2, 'Médio Direito'),
    (3, 'Anelar Direito'),
    (4, 'Mínimo Direito'),
    (5, 'Polegar Esquerdo'),
    (6, 'Indicador Esquerdo'),
    (7, 'Médio Esquerdo'),
    (8, 'Anelar Esquerdo'),
    (9, 'Mínimo Esquerdo')
ON CONFLICT (id) DO UPDATE SET description = EXCLUDED.description;

-- 4. Impressões digitais
CREATE TABLE IF NOT EXISTS fingerprints (
    person_id BIGINT NOT NULL REFERENCES people (id) ON DELETE CASCADE,
    position_id SMALLINT NOT NULL REFERENCES fingerprint_position (id),
    image_bytes BYTEA NOT NULL,
    image_format VARCHAR(3) NOT NULL CHECK (image_format IN ('png', 'wsq')),
    template_bytes BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (person_id, position_id)
);

-- 5. Histórico de conversões para WSQ (/convertFingerprint)
-- Sequência com incremento 50 = alocação padrão do Hibernate para PanacheEntity.
CREATE SEQUENCE IF NOT EXISTS converted_fingerprints_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE IF NOT EXISTS converted_fingerprints (
    id BIGINT PRIMARY KEY,
    original_image BYTEA NOT NULL,
    wsq_image BYTEA,
    version VARCHAR(10) NOT NULL,
    status VARCHAR(20) NOT NULL,
    error_message TEXT,
    -- TIMESTAMP (sem fuso) porque a entidade usa LocalDateTime e o Hibernate valida o tipo.
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 6. Biometria facial: contratos de modelo
CREATE TABLE IF NOT EXISTS face_model_contracts (
    id BIGSERIAL PRIMARY KEY,
    purpose VARCHAR(50) NOT NULL DEFAULT 'identification',
    model_id VARCHAR(100) NOT NULL,
    model_digest CHAR(64) NOT NULL,
    preprocessing_version VARCHAR(50) NOT NULL,
    embedding_dimension INTEGER NOT NULL CHECK (embedding_dimension = 512),
    norm_tolerance REAL NOT NULL DEFAULT 0.002 CHECK (norm_tolerance > 0),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (model_id, model_digest, preprocessing_version)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_face_model_contract_active_purpose
    ON face_model_contracts (purpose)
    WHERE active;

-- Modelo padrão: InsightFace buffalo_l (ArcFace ResNet50).
-- Só nasce ativo se nenhum outro contrato de identificação já estiver ativo.
INSERT INTO face_model_contracts (
    purpose, model_id, model_digest, preprocessing_version, embedding_dimension, norm_tolerance, active
)
SELECT
    'identification',
    'buffalo_l',
    '4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43',
    'v1',
    512,
    0.002,
    NOT EXISTS (
        SELECT 1 FROM face_model_contracts WHERE purpose = 'identification' AND active
    )
ON CONFLICT (model_id, model_digest, preprocessing_version) DO NOTHING;

-- 7. Biometria facial: faces capturadas
CREATE TABLE IF NOT EXISTS faces (
    id BIGSERIAL PRIMARY KEY,
    person_id BIGINT NOT NULL REFERENCES people (id) ON DELETE CASCADE,
    image_bytes BYTEA NOT NULL,
    image_format VARCHAR(4) NOT NULL CHECK (image_format IN ('png', 'jpeg')),
    image_sha256 CHAR(64) NOT NULL,
    detection_score REAL NOT NULL CHECK (detection_score >= 0 AND detection_score <= 1),
    image_width INTEGER CHECK (image_width IS NULL OR image_width > 0),
    image_height INTEGER CHECK (image_height IS NULL OR image_height > 0),
    box_x INTEGER,
    box_y INTEGER,
    box_width INTEGER CHECK (box_width IS NULL OR box_width > 0),
    box_height INTEGER CHECK (box_height IS NULL OR box_height > 0),
    aligned_image BYTEA,
    pose_yaw REAL,
    pose_pitch REAL,
    pose_roll REAL,
    sharpness REAL,
    brightness REAL,
    liveness_score REAL CHECK (liveness_score IS NULL OR (liveness_score >= 0 AND liveness_score <= 1)),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

COMMENT ON COLUMN faces.aligned_image IS
    'Rosto normalizado (alinhamento ArcFace pelos 5 pontos de referência), PNG quadrado; é a imagem que o reconhecimento vê';
COMMENT ON COLUMN faces.pose_yaw IS 'Giro da cabeça para os lados, em graus';
COMMENT ON COLUMN faces.pose_pitch IS 'Inclinação da cabeça para cima/baixo, em graus';
COMMENT ON COLUMN faces.pose_roll IS 'Inclinação lateral da cabeça, em graus';
COMMENT ON COLUMN faces.sharpness IS 'Variância do Laplaciano do rosto normalizado 112x112 (maior = mais nítido)';
COMMENT ON COLUMN faces.brightness IS 'Média de cinza do rosto normalizado 112x112 (0..255)';
COMMENT ON COLUMN faces.liveness_score IS 'Probabilidade de rosto real da prova de vida passiva (0..1)';

CREATE INDEX IF NOT EXISTS idx_faces_person_created
    ON faces (person_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_faces_image_sha256
    ON faces (image_sha256);

-- 8. Biometria facial: embeddings
CREATE TABLE IF NOT EXISTS face_embeddings (
    id BIGSERIAL PRIMARY KEY,
    face_id BIGINT NOT NULL REFERENCES faces (id) ON DELETE CASCADE,
    contract_id BIGINT NOT NULL REFERENCES face_model_contracts (id),
    embedding vector(512) NOT NULL,
    embedding_norm REAL NOT NULL CHECK (embedding_norm > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (face_id, contract_id),
    CHECK (vector_dims(embedding) = 512)
);

CREATE INDEX IF NOT EXISTS idx_face_embeddings_contract_face
    ON face_embeddings (contract_id, face_id);

-- Índice ANN para ORDER BY embedding <=> ? (distância de cosseno) em FaceRepository.
CREATE INDEX IF NOT EXISTS idx_face_embeddings_hnsw_cosine
    ON face_embeddings USING hnsw (embedding vector_cosine_ops);
