package dev.biocapture.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import com.machinezoo.sourceafis.FingerprintTemplate;

import dev.biocapture.api.dto.FingerprintMatch;
import dev.biocapture.api.dto.SearchResponse;
import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.cache.CachedFingerprint;
import dev.biocapture.cache.TemplateCache;
import dev.biocapture.config.FingerprintConfig;
import dev.biocapture.error.ApiException;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class SearchService {
    private static final Comparator<FingerprintMatch> ORDER = Comparator
            .comparingDouble(FingerprintMatch::score).reversed()
            .thenComparing(FingerprintMatch::identifier)
            .thenComparingInt(FingerprintMatch::position);

    /** Abaixo disso o custo de dividir o trabalho supera o ganho do paralelismo. */
    static final int MIN_CANDIDATES_PER_WORKER = 256;

    private final FingerprintProcessor processor;
    private final TemplateCache cache;
    private final int parallelism;
    private final ExecutorService executor;

    public SearchService(FingerprintProcessor processor, TemplateCache cache, FingerprintConfig config) {
        this.processor = processor;
        this.cache = cache;
        this.parallelism = config.searchParallelism() > 0
                ? config.searchParallelism()
                : Runtime.getRuntime().availableProcessors();
        this.executor = parallelism > 1 ? Executors.newFixedThreadPool(parallelism, daemonThreads()) : null;
    }

    @PreDestroy
    void shutdown() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    public SearchResponse search(byte[] probeBytes) {
        return search(probeBytes, null);
    }

    /**
     * @param limit número máximo de resultados, ou {@code null} para todos acima do limiar.
     */
    public SearchResponse search(byte[] probeBytes, Integer limit) {
        if (!cache.loaded()) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Cache biométrico ainda não está pronto");
        }
        var probe = processor.process(probeBytes).template();
        var ordered = match(probe, cache.snapshot()).stream().sorted(ORDER);
        if (limit != null) {
            ordered = ordered.limit(limit);
        }
        return new SearchResponse(ordered.toList());
    }

    /** Compara o probe com todos os candidatos e devolve os que atingem o limiar (sem ordenação). */
    List<FingerprintMatch> match(FingerprintTemplate probe, List<CachedFingerprint> candidates) {
        var workers = executor == null ? 1 : Math.min(parallelism, candidates.size() / MIN_CANDIDATES_PER_WORKER);
        if (workers <= 1) {
            return matchRange(probe, candidates);
        }
        var chunkSize = (candidates.size() + workers - 1) / workers;
        var futures = new ArrayList<Future<List<FingerprintMatch>>>(workers);
        for (int from = 0; from < candidates.size(); from += chunkSize) {
            var chunk = candidates.subList(from, Math.min(from + chunkSize, candidates.size()));
            futures.add(executor.submit(() -> matchRange(probe, chunk)));
        }
        var matches = new ArrayList<FingerprintMatch>();
        try {
            for (var future : futures) {
                matches.addAll(future.get());
            }
        } catch (InterruptedException exception) {
            futures.forEach(future -> future.cancel(true));
            Thread.currentThread().interrupt();
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Busca biométrica interrompida");
        } catch (ExecutionException exception) {
            futures.forEach(future -> future.cancel(true));
            if (exception.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Falha na busca biométrica", exception.getCause());
        }
        return matches;
    }

    private List<FingerprintMatch> matchRange(FingerprintTemplate probe, List<CachedFingerprint> candidates) {
        // Um matcher por tarefa: não dependemos de o FingerprintMatcher ser thread-safe.
        var matcher = processor.matcher(probe);
        var threshold = processor.matchThreshold();
        var matches = new ArrayList<FingerprintMatch>();
        for (var candidate : candidates) {
            var score = matcher.match(candidate.template());
            if (score >= threshold) {
                matches.add(new FingerprintMatch(
                        candidate.identifier(), candidate.name(), candidate.position(), score));
            }
        }
        return matches;
    }

    private static java.util.concurrent.ThreadFactory daemonThreads() {
        var counter = new AtomicInteger();
        return runnable -> {
            var thread = new Thread(runnable, "fingerprint-search-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
