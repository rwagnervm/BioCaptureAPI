CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE face_model_contracts (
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

CREATE UNIQUE INDEX uq_face_model_contract_active_purpose
    ON face_model_contracts (purpose)
    WHERE active;

CREATE TABLE faces (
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

CREATE INDEX idx_faces_person_created
    ON faces (person_id, created_at DESC);

CREATE TABLE face_embeddings (
    id BIGSERIAL PRIMARY KEY,
    face_id BIGINT NOT NULL REFERENCES faces (id) ON DELETE CASCADE,
    contract_id BIGINT NOT NULL REFERENCES face_model_contracts (id),
    embedding vector(512) NOT NULL,
    embedding_norm REAL NOT NULL CHECK (embedding_norm > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (face_id, contract_id),
    CHECK (vector_dims(embedding) = 512)
);

CREATE INDEX idx_face_embeddings_contract_face
    ON face_embeddings (contract_id, face_id);