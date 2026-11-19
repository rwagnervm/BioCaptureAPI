package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record CompareJsonRequest(
        @Schema(description = "Probe fingerprint, base64-encoded: a WSQ file or an image (PNG, JPEG, BMP) of a finger") @NotBlank String probe,
        @Schema(description = "Candidate fingerprint, base64-encoded, compared with the probe") @NotBlank String candidate) {
}