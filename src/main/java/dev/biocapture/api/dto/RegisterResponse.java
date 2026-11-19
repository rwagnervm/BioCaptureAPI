package dev.biocapture.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import java.util.List;

public record RegisterResponse(
        @Schema(description = "Identifier of the enrolled person") String identifier,
        @Schema(description = "Finger positions stored in this request") List<Integer> positions,
        @Schema(description = "Id of the stored face, or null when no face was sent") Long faceId,
        @Schema(description = "True when the person was created, false when an existing one was updated") boolean created) {
}