package dev.biocapture.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CompareJsonRequest(
        @NotBlank String probe,
        @NotBlank String candidate) {
}