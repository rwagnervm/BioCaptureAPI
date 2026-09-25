package dev.biocapture.application;

import java.util.List;

import dev.biocapture.cache.CachedFingerprint;

public record RegisterResult(
        long personId,
        String identifier,
        String name,
        List<Integer> positions,
        List<CachedFingerprint> changed,
        Long faceId,
        boolean created) {
}