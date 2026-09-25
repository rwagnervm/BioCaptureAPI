CREATE TABLE IF NOT EXISTS people (
    id BIGSERIAL PRIMARY KEY,
    public_identifier VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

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
