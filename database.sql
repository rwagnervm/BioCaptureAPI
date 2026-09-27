-- =============================================================================
-- BioCaptureAPI - Esquema Consolidado do Banco de Dados PostgreSQL (pgvector)
-- =============================================================================

-- 1. Extensões
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. Tabela de Pessoas
CREATE TABLE IF NOT EXISTS people (
    id BIGSERIAL PRIMARY KEY,
    public_identifier VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Biometria Digital: Posições das Digitais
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

-- 4. Biometria Digital: Impressões Digitais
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

-- 5. Biometria Facial: Contratos de Modelos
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

-- Modelo oficial padrão: InsightFace buffalo_l (ArcFace ResNet50)
INSERT INTO face_model_contracts (
    purpose,
    model_id,
    model_digest,
    preprocessing_version,
    embedding_dimension,
    norm_tolerance,
    active
) VALUES (
    'identification',
    'buffalo_l',
    '4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43',
    'v1',
    512,
    0.002,
    TRUE
) ON CONFLICT (model_id, model_digest, preprocessing_version)
DO UPDATE SET active = TRUE;

-- Modelo de teste automatizado (inativo por padrão)
INSERT INTO face_model_contracts (
    purpose,
    model_id,
    model_digest,
    preprocessing_version,
    embedding_dimension,
    norm_tolerance,
    active
) VALUES (
    'identification',
    'test-model',
    'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
    'test-v1',
    512,
    0.002,
    FALSE
) ON CONFLICT (model_id, model_digest, preprocessing_version)
DO NOTHING;

-- 6. Biometria Facial: Faces Capturadas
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
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_faces_person_created
    ON faces (person_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_faces_image_sha256
    ON faces (image_sha256);

-- 7. Biometria Facial: Vetores / Embeddings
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
