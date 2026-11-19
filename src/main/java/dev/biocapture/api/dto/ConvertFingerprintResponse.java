package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record ConvertFingerprintResponse(
        @Schema(description = "Generated WSQ file, base64-encoded")
        String wsqImage
) {
}
