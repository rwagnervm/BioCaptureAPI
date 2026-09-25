package dev.biocapture.persistence;

public record FaceSearchCandidate(
        long faceId,
        String identifier,
        String name,
        float[] embedding,
        double distance) {
}