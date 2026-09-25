package dev.biocapture.api.dto;

import jakarta.validation.constraints.NotBlank;

public record SearchJsonRequest(@NotBlank String base64) {
}