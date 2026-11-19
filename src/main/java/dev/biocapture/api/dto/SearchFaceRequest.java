package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record SearchFaceRequest(@Schema(description = "Probe photo, base64-encoded (JPEG or PNG), with a single frontal face") @NotBlank String base64) {
}