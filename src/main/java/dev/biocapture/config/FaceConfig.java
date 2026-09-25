package dev.biocapture.config;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "biocapture.face")
public interface FaceConfig {
    boolean enabled();

    String apiKey();

    String modelId();

    String modelDigest();

    String preprocessingVersion();

    int embeddingDimension();

    double normTolerance();

    double matchThreshold();

    long maxImageBytes();

    long maxPixels();
}