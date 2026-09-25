package dev.biocapture.biometrics;

import com.machinezoo.sourceafis.FingerprintTemplate;

public record ProcessedFingerprint(
        byte[] imageBytes,
        ImageFormat imageFormat,
        FingerprintTemplate template,
        byte[] serializedTemplate) {
}