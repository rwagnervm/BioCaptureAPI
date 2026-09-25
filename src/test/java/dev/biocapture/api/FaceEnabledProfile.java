package dev.biocapture.api;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class FaceEnabledProfile implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.ofEntries(
                Map.entry("biocapture.face.enabled", "true"),
                Map.entry("biocapture.face.api-key", "0123456789abcdef"),
                Map.entry("biocapture.face.model-id", "test-model"),
                Map.entry("biocapture.face.model-digest",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
                Map.entry("biocapture.face.preprocessing-version", "test-v1"),
                Map.entry("biocapture.face.embedding-dimension", "512"),
                Map.entry("biocapture.face.match-threshold", "0.4"),
                Map.entry("quarkus.datasource.devservices.image-name", "pgvector/pgvector:0.8.6-pg18"),
                Map.entry("quarkus.flyway.locations", "db/migration,db/face-migration"));
    }
}