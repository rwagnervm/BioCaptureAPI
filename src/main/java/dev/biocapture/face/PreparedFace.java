package dev.biocapture.face;

public record PreparedFace(
        byte[] imageBytes,
        String imageFormat,
        String imageSha256,
        ValidatedFaceEmbedding embedding) {
    public PreparedFace {
        imageBytes = imageBytes.clone();
    }

    @Override
    public byte[] imageBytes() {
        return imageBytes.clone();
    }
}