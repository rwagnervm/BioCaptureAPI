package dev.biocapture.api.dto;

import jakarta.validation.constraints.NotBlank;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record ConvertFingerprintRequest(
        @NotBlank(message = "A imagem em base64 é obrigatória")
        @Schema(description = "Fingerprint image, base64-encoded (PNG, JPEG or BMP)", required = true)
        String image
) {
}
