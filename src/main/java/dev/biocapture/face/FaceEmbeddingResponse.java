package dev.biocapture.face;

import com.fasterxml.jackson.annotation.JsonProperty;

public record FaceEmbeddingResponse(
        float[] embedding,
        int dimension,
        @JsonProperty("detection_score") double detectionScore,
        @JsonProperty("model_id") String modelId,
        @JsonProperty("model_digest") String modelDigest,
        @JsonProperty("preprocessing_version") String preprocessingVersion,
        @JsonProperty("liveness_score") Double livenessScore,
        @JsonProperty("liveness_model") String livenessModel,
        FaceQuality quality,
        @JsonProperty("aligned_face") String alignedFace) {
}