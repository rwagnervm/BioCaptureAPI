-- Desativa contrato anterior para identification
UPDATE face_model_contracts
SET active = FALSE
WHERE purpose = 'identification' AND active = TRUE;

-- Cadastra e ativa o modelo oficial InsightFace buffalo_l (ArcFace ResNet50)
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
