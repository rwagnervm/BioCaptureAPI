-- Desativa qualquer contrato ativo anterior para identification antes de ativar este
UPDATE face_model_contracts
SET active = FALSE
WHERE purpose = 'identification' AND active = TRUE;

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
    TRUE
) ON CONFLICT (model_id, model_digest, preprocessing_version)
DO UPDATE SET active = TRUE;

