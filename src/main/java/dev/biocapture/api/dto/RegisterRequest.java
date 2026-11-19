package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @Schema(description = "Unique identifier of the person, for example a CPF", example = "12345678900") @NotBlank @Size(max = 100) String identifier,
        @Schema(description = "Person name (optional)", example = "Maria da Silva") @Size(max = 200) String name,
        @Schema(description = "Up to 10 fingerprints, one per finger position (optional)") @Size(max = 10) List<@Valid FingerprintInput> fingerprints,
        @Schema(description = "Face photo (optional)") @Valid FaceInput face) {
}