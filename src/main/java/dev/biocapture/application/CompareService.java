package dev.biocapture.application;

import dev.biocapture.biometrics.FingerprintProcessor;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class CompareService {
    private final FingerprintProcessor processor;

    public CompareService(FingerprintProcessor processor) {
        this.processor = processor;
    }

    public double compare(byte[] probeBytes, byte[] candidateBytes) {
        var probe = processor.process(probeBytes).template();
        var candidate = processor.process(candidateBytes).template();
        return processor.compare(probe, candidate);
    }
}