package dev.biocapture.api.dto;

import jakarta.validation.constraints.NotBlank;

public record FaceInput(@NotBlank String base64) {
}