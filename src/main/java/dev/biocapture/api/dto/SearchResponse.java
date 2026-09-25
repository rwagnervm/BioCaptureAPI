package dev.biocapture.api.dto;

import java.util.List;

public record SearchResponse(List<FingerprintMatch> matches) {
}