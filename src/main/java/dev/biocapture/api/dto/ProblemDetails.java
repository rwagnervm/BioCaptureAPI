package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
@Schema(description = "Error body (RFC 9457 problem details)")
public record ProblemDetails(
        @Schema(description = "Problem type URI", example = "about:blank") String type,
        @Schema(description = "HTTP reason phrase", example = "Unprocessable Content") String title,
        @Schema(description = "HTTP status code") int status,
        @Schema(description = "Human-readable explanation of what went wrong and how to fix it") String detail,
        @Schema(description = "Request path", example = "/searchFace") String instance) {
}