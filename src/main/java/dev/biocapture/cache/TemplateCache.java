package dev.biocapture.cache;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.persistence.FingerprintId;
import dev.biocapture.persistence.FingerprintRepository;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class TemplateCache {
    private final AtomicReference<List<CachedFingerprint>> snapshot = new AtomicReference<>(List.of());
    private final FingerprintRepository fingerprints;
    private final FingerprintProcessor processor;
    private volatile boolean loaded;

    public TemplateCache(FingerprintRepository fingerprints, FingerprintProcessor processor) {
        this.fingerprints = fingerprints;
        this.processor = processor;
    }

    @Transactional
    void onStart(@Observes StartupEvent event) {
        var candidates = new ArrayList<CachedFingerprint>();
        var rows = fingerprints.listCacheRows();
        for (var row : rows) {
            var template = deserializeOrNull(row.templateBytes());
            if (template == null) {
                var fingerprint = fingerprints.findByIdOptional(
                        new FingerprintId(row.personId(), row.positionId()))
                        .orElseThrow(() -> new IllegalStateException("Fingerprint removida durante a carga do cache"));
                try {
                    var rebuilt = processor.process(fingerprint.imageBytes);
                    template = rebuilt.template();
                    fingerprint.templateBytes = rebuilt.serializedTemplate();
                } catch (RuntimeException exception) {
                    throw new IllegalStateException(
                            "Não foi possível carregar todos os registros da tabela fingerprints no cache",
                            exception);
                }
            }
            candidates.add(new CachedFingerprint(
                    row.personId(),
                    row.identifier(),
                    row.name(),
                    row.positionId(),
                    template));
        }
        snapshot.set(List.copyOf(candidates));
        loaded = true;
        if (candidates.size() != rows.size()) {
            throw new IllegalStateException("Cache biométrico incompleto");
        }
    }

    private com.machinezoo.sourceafis.FingerprintTemplate deserializeOrNull(byte[] serialized) {
        if (serialized == null) {
            return null;
        }
        try {
            return processor.deserialize(serialized);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    public List<CachedFingerprint> snapshot() {
        return snapshot.get();
    }

    public boolean loaded() {
        return loaded;
    }

    public int size() {
        return snapshot.get().size();
    }

    void afterCommit(@Observes(during = TransactionPhase.AFTER_SUCCESS) FingerprintsCommitted event) {
        mergePerson(event.personId(), event.identifier(), event.name(), event.changed());
    }

    private void mergePerson(long personId, String identifier, String name, List<CachedFingerprint> changed) {
        Set<Integer> changedPositions = changed.stream()
                .map(CachedFingerprint::position)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        snapshot.updateAndGet(current -> {
            var updated = new ArrayList<CachedFingerprint>(current.size() + changed.size());
            for (var candidate : current) {
                if (candidate.personId() != personId) {
                    updated.add(candidate);
                } else if (!changedPositions.contains(candidate.position())) {
                    updated.add(new CachedFingerprint(
                            personId, identifier, name, candidate.position(), candidate.template()));
                }
            }
            updated.addAll(changed);
            return List.copyOf(updated);
        });
    }
}