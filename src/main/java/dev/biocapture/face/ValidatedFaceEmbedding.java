package dev.biocapture.face;

/**
 * Embedding validado contra o contrato do modelo, com o que o face-service mediu da mesma imagem.
 *
 * @param livenessScore probabilidade de rosto real; {@code null} quando a prova de vida está desligada
 * @param quality       pose e métricas de qualidade; {@code null} quando o serviço não as calcula
 * @param alignedFace   rosto normalizado (alinhamento ArcFace) em PNG; {@code null} quando ausente
 */
public record ValidatedFaceEmbedding(
        float[] values,
        double detectionScore,
        Double livenessScore,
        FaceQuality quality,
        byte[] alignedFace) {
    public ValidatedFaceEmbedding {
        values = values.clone();
        alignedFace = alignedFace == null ? null : alignedFace.clone();
    }

    @Override
    public float[] values() {
        return values.clone();
    }

    @Override
    public byte[] alignedFace() {
        return alignedFace == null ? null : alignedFace.clone();
    }
}
