package dev.biocapture.api.dto;

import jakarta.validation.constraints.NotBlank;

public record SearchFaceRequest(@NotBlank String base64) {
}