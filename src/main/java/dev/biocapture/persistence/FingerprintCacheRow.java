package dev.biocapture.persistence;

public record FingerprintCacheRow(
        Long personId,
        String identifier,
        String name,
        Short positionId,
        byte[] templateBytes) {
}