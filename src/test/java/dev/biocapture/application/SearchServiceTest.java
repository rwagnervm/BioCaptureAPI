package dev.biocapture.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.biocapture.api.dto.FingerprintMatch;
import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.cache.CachedFingerprint;
import dev.biocapture.cache.TemplateCache;
import dev.biocapture.config.FingerprintConfig;

class SearchServiceTest {
    private static final Comparator<FingerprintMatch> BY_IDENTIFIER =
            Comparator.comparing(FingerprintMatch::identifier);

    @Test
    void parallelMatchingFindsExactlyTheSameCandidatesAsSequentialMatching() throws IOException {
        var parallel = service(4);
        var sequential = service(1);
        var probe = parallel.processor().process(fixture()).template();

        // 3 trabalhadores * 256 + sobra, para exercitar a divisão em blocos desiguais.
        var candidates = new ArrayList<CachedFingerprint>();
        for (int index = 0; index < 3 * SearchService.MIN_CANDIDATES_PER_WORKER + 17; index++) {
            candidates.add(new CachedFingerprint(index, "person-" + index, null, index % 10, probe));
        }

        var expected = sorted(sequential.service().match(probe, candidates));
        var actual = sorted(parallel.service().match(probe, candidates));

        assertEquals(candidates.size(), expected.size());
        assertEquals(expected, actual);
        parallel.service().shutdown();
    }

    private static List<FingerprintMatch> sorted(List<FingerprintMatch> matches) {
        return matches.stream().sorted(BY_IDENTIFIER).toList();
    }

    private record Fixture(SearchService service, FingerprintProcessor processor) {
    }

    private static Fixture service(int parallelism) {
        var config = new FingerprintConfig() {
            @Override
            public double dpi() {
                return 500;
            }

            @Override
            public double matchThreshold() {
                return 40;
            }

            @Override
            public long maxImageBytes() {
                return 5_242_880;
            }

            @Override
            public long maxPixels() {
                return 4_000_000;
            }

            @Override
            public int searchParallelism() {
                return parallelism;
            }
        };
        var processor = new FingerprintProcessor(config);
        return new Fixture(new SearchService(processor, new TemplateCache(null, processor), config), processor);
    }

    private static byte[] fixture() throws IOException {
        try (var stream = SearchServiceTest.class.getResourceAsStream("/fixtures/probe.wsq")) {
            return stream.readAllBytes();
        }
    }
}
