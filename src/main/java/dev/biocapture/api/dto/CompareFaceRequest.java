package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record CompareFaceRequest(
                @Schema(description = "Probe photo, base64-encoded (JPEG or PNG)") @NotBlank(message = "A imagem facial de teste (probe) em base64 é obrigatória") String probe,
                @Schema(description = "Candidate photo, base64-encoded (JPEG or PNG), compared with the probe") @NotBlank(message = "A imagem facial candidata em base64 é obrigatória") String candidate) {
}
