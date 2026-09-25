package dev.biocapture.cache;

import java.util.List;

public record FingerprintsCommitted(
        long personId,
        String identifier,
        String name,
        List<CachedFingerprint> changed) {
}