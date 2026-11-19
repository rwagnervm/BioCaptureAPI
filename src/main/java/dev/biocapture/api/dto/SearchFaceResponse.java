package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
public record SearchFaceResponse(
        @Schema(description = "True when the best face reached the match threshold") boolean matched,
        @Schema(description = "Cosine similarity of the best face (0 to 1); null when there are no enrolled faces") Double score,
        @Schema(description = "Id of the matched face; null when not matched") Long faceId,
        @Schema(description = "Identifier of the matched person; null when not matched") String identifier,
        @Schema(description = "Name of the matched person; null when not matched or unnamed") String name) {
    public static SearchFaceResponse empty() {
        return new SearchFaceResponse(false, null, null, null, null);
    }

    public static SearchFaceResponse belowThreshold(double score) {
        return new SearchFaceResponse(false, score, null, null, null);
    }
}