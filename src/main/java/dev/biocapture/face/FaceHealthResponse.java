package dev.biocapture.face;

import com.fasterxml.jackson.annotation.JsonProperty;

public record FaceHealthResponse(
        String status,
        @JsonProperty("model_id") String modelId,
        String provider,
        @JsonProperty("liveness_model") String livenessModel) {
}