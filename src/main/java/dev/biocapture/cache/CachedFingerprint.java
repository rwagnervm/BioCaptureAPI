package dev.biocapture.cache;

import com.machinezoo.sourceafis.FingerprintTemplate;

public record CachedFingerprint(
        long personId,
        String identifier,
        String name,
        int position,
        FingerprintTemplate template) {
}