package dev.biocapture.face;

public record ValidatedFaceEmbedding(float[] values, double detectionScore) {
    public ValidatedFaceEmbedding {
        values = values.clone();
    }

    @Override
    public float[] values() {
        return values.clone();
    }
}