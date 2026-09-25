package dev.biocapture.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record FingerprintInput(
        @NotNull @Min(0) @Max(9) Integer position,
        @NotBlank String base64) {
}