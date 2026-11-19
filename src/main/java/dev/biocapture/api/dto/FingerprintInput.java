package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record FingerprintInput(
        @Schema(description = "Finger position, 0 to 9 (0 = right thumb ... 9 = left little finger)") @NotNull @Min(0) @Max(9) Integer position,
        @Schema(description = "Fingerprint image, base64-encoded: a WSQ file or an image (PNG, JPEG, BMP) of a finger") @NotBlank String base64) {
}