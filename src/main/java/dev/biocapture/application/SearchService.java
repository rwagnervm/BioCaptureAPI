package dev.biocapture.application;

import java.util.Comparator;

import dev.biocapture.api.dto.FingerprintMatch;
import dev.biocapture.api.dto.SearchResponse;
import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.cache.TemplateCache;
import dev.biocapture.error.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class SearchService {
    private static final Comparator<FingerprintMatch> ORDER = Comparator
            .comparingDouble(FingerprintMatch::score).reversed()
            .thenComparing(FingerprintMatch::identifier)
            .thenComparingInt(FingerprintMatch::position);

    private final FingerprintProcessor processor;
    private final TemplateCache cache;

    public SearchService(FingerprintProcessor processor, TemplateCache cache) {
        this.processor = processor;
        this.cache = cache;
    }

    public SearchResponse search(byte[] probeBytes) {
        if (!cache.loaded()) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Cache biométrico ainda não está pronto");
        }
        var probe = processor.process(probeBytes).template();
        var matcher = processor.matcher(probe);
        var threshold = processor.matchThreshold();
        var matches = cache.snapshot().stream()
                .map(candidate -> new FingerprintMatch(
                        candidate.identifier(),
                        candidate.name(),
                        candidate.position(),
                        matcher.match(candidate.template())))
                .filter(match -> match.score() >= threshold)
                .sorted(ORDER)
                .toList();
        return new SearchResponse(matches);
    }
}