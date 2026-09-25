package dev.biocapture.config;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "biocapture.fingerprint")
public interface FingerprintConfig {
    double dpi();

    double matchThreshold();

    long maxImageBytes();

    long maxPixels();
}