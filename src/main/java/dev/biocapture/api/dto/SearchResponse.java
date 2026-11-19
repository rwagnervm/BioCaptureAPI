package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import java.util.List;

public record SearchResponse(@Schema(description = "Matches whose score reached the fingerprint match threshold, best first") List<FingerprintMatch> matches) {
}