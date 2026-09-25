package dev.biocapture.observability;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

import dev.biocapture.config.FaceConfig;
import dev.biocapture.face.FaceEmbeddingGateway;
import jakarta.enterprise.context.ApplicationScoped;

@Readiness
@ApplicationScoped
public class FaceServiceHealthCheck implements HealthCheck {
    private final FaceEmbeddingGateway gateway;
    private final FaceConfig config;

    public FaceServiceHealthCheck(FaceEmbeddingGateway gateway, FaceConfig config) {
        this.gateway = gateway;
        this.config = config;
    }

    @Override
    public HealthCheckResponse call() {
        if (!config.enabled()) {
            return HealthCheckResponse.named("face-service")
                    .up()
                    .withData("enabled", false)
                    .build();
        }
        return HealthCheckResponse.named("face-service")
                .status(gateway.ready())
                .withData("enabled", true)
                .withData("model", config.modelId())
                .build();
    }
}