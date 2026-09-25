package dev.biocapture.observability;

import dev.biocapture.cache.TemplateCache;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.Startup;
import jakarta.enterprise.context.ApplicationScoped;

@Startup
@ApplicationScoped
public class TemplateCacheMetrics {
    public TemplateCacheMetrics(MeterRegistry registry, TemplateCache cache) {
        Gauge.builder("biocapture.templates.cached", cache, TemplateCache::size)
                .description("Quantidade de templates biométricos no cache")
                .register(registry);
    }
}