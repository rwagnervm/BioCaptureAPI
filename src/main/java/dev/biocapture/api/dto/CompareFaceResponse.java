package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
public record CompareFaceResponse(
                @Schema(description = "True when the score reached the face match threshold") boolean matched,
                @Schema(description = "Cosine similarity between the two faces (0 to 1, higher is more similar)") double score) {
}
