package dev.biocapture.application;

import java.time.LocalDateTime;

import dev.biocapture.persistence.ConvertedFingerprint;
import dev.biocapture.persistence.ConvertedFingerprintRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class ConvertedFingerprintService {
    private final ConvertedFingerprintRepository repository;

    public ConvertedFingerprintService(ConvertedFingerprintRepository repository) {
        this.repository = repository;
    }

    /**
     * Grava em transação própria. Erros (inclusive os que só aparecem no commit)
     * propagam para o chamador, que decide como tratá-los.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void record(byte[] originalImage, byte[] wsqImage, String version, String status, String errorMessage) {
        var entity = new ConvertedFingerprint();
        entity.originalImage = originalImage;
        entity.wsqImage = wsqImage;
        entity.version = version;
        entity.status = status;
        entity.errorMessage = errorMessage;
        entity.createdAt = LocalDateTime.now();
        repository.persist(entity);
    }
}
