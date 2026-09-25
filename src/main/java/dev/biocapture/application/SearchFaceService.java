package dev.biocapture.application;

import dev.biocapture.api.dto.SearchFaceResponse;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.face.FaceEmbeddingGateway;
import dev.biocapture.persistence.FaceRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class SearchFaceService {
    private final FaceEmbeddingGateway gateway;
    private final FaceRepository faces;
    private final FaceConfig config;

    public SearchFaceService(FaceEmbeddingGateway gateway, FaceRepository faces, FaceConfig config) {
        this.gateway = gateway;
        this.faces = faces;
        this.config = config;
    }

    public SearchFaceResponse search(byte[] image) {
        var probe = gateway.extract(image).values();
        var candidate = faces.nearest(probe);
        if (candidate.isEmpty()) {
            return SearchFaceResponse.empty();
        }
        var nearest = candidate.orElseThrow();
        var score = cosine(probe, nearest.embedding());
        if (score < config.matchThreshold()) {
            return SearchFaceResponse.belowThreshold(score);
        }
        return new SearchFaceResponse(true, score, nearest.faceId(), nearest.identifier(), nearest.name());
    }

    private double cosine(float[] left, float[] right) {
        if (left.length != right.length) {
            throw new IllegalStateException("Dimensões de embeddings faciais incompatíveis");
        }
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int index = 0; index < left.length; index++) {
            dot += (double) left[index] * right[index];
            leftNorm += (double) left[index] * left[index];
            rightNorm += (double) right[index] * right[index];
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}