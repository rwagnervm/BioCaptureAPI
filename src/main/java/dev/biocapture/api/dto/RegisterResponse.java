package dev.biocapture.api.dto;

import java.util.List;

public record RegisterResponse(String identifier, List<Integer> positions, Long faceId, boolean created) {
}