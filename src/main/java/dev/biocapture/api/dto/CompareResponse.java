package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
public record CompareResponse(@Schema(description = "SourceAFIS similarity score (higher is more similar, not limited to 1); at or above the fingerprint match threshold means the same finger") double score) {
}