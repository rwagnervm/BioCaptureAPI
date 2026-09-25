package dev.biocapture.api.dto;

public record SearchFaceResponse(
        boolean matched,
        Double score,
        Long faceId,
        String identifier,
        String name) {
    public static SearchFaceResponse empty() {
        return new SearchFaceResponse(false, null, null, null, null);
    }

    public static SearchFaceResponse belowThreshold(double score) {
        return new SearchFaceResponse(false, score, null, null, null);
    }
}