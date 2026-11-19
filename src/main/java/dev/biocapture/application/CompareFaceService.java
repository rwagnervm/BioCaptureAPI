package dev.biocapture.application;

import dev.biocapture.api.dto.CompareFaceResponse;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.face.FaceEmbeddingGateway;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class CompareFaceService {
    private final FaceEmbeddingGateway gateway;
    private final FaceConfig config;

    public CompareFaceService(FaceEmbeddingGateway gateway, FaceConfig config) {
        this.gateway = gateway;
        this.config = config;
    }

    public CompareFaceResponse compare(byte[] probeImage, byte[] candidateImage) {
        var probe = gateway.extract(probeImage).values();
        var candidate = gateway.extract(candidateImage).values();
        double score = cosine(probe, candidate);
        boolean matched = score >= config.matchThreshold();
        return new CompareFaceResponse(matched, score);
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
