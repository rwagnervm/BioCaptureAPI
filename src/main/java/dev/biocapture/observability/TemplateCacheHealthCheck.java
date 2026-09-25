package dev.biocapture.observability;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

import dev.biocapture.cache.TemplateCache;
import jakarta.enterprise.context.ApplicationScoped;

@Readiness
@ApplicationScoped
public class TemplateCacheHealthCheck implements HealthCheck {
    private final TemplateCache cache;

    public TemplateCacheHealthCheck(TemplateCache cache) {
        this.cache = cache;
    }

    @Override
    public HealthCheckResponse call() {
        return HealthCheckResponse.named("fingerprint-template-cache")
                .status(cache.loaded())
                .withData("templates", cache.size())
                .build();
    }
}