package dev.biocapture.api.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(max = 100) String identifier,
        @Size(max = 200) String name,
        @Size(max = 10) List<@Valid FingerprintInput> fingerprints,
        @Valid FaceInput face) {
}