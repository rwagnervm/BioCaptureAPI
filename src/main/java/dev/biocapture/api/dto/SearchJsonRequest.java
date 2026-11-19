package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record SearchJsonRequest(@Schema(description = "Probe fingerprint, base64-encoded: a WSQ file or an image of a finger") @NotBlank String base64) {
}