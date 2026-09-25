package dev.biocapture.api.dto;

public record FingerprintMatch(
        String identifier,
        String name,
        int position,
        double score) {
}