package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
public record FingerprintMatch(
        @Schema(description = "Identifier of the matched person") String identifier,
        @Schema(description = "Name of the matched person; null when unnamed") String name,
        @Schema(description = "Finger position of the matched fingerprint, 0 to 9") int position,
        @Schema(description = "SourceAFIS similarity score (higher is more similar, not limited to 1)") double score) {
}