package dev.biocapture.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ProductionConfigGuardTest {
    private static final String STRONG_KEY = "0123456789abcdef0123456789abcdef";
    private static final String FACE_KEY = "face-service-secret-0001";

    @Test
    void acceptsAuthenticatedConfigurationWithApiKeys() {
        assertEquals(List.of(), ProductionConfigGuard.problems(true, false, List.of(STRONG_KEY), true, FACE_KEY));
    }

    @Test
    void acceptsOidcWithoutApiKeys() {
        assertEquals(List.of(), ProductionConfigGuard.problems(true, true, List.of(), false, "irrelevant"));
    }

    @Test
    void rejectsDisabledAuthentication() {
        var problems = ProductionConfigGuard.problems(false, false, List.of(STRONG_KEY), false, FACE_KEY);
        assertEquals(List.of("AUTH_ENABLED deve ser true"), problems);
    }

    @Test
    void rejectsAuthenticationWithoutAnyMechanism() {
        var problems = ProductionConfigGuard.problems(true, false, List.of(" "), false, FACE_KEY);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("API_KEYS"));
    }

    @Test
    void rejectsWeakApiKeys() {
        var problems = ProductionConfigGuard.problems(true, false, List.of(STRONG_KEY, "short"), false, FACE_KEY);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("32"));
    }

    @Test
    void rejectsDevelopmentFaceKeyOnlyWhenFaceIsEnabled() {
        assertEquals(1, ProductionConfigGuard.problems(
                true, false, List.of(STRONG_KEY), true, ProductionConfigGuard.DEVELOPMENT_FACE_API_KEY).size());
        assertEquals(List.of(), ProductionConfigGuard.problems(
                true, false, List.of(STRONG_KEY), false, ProductionConfigGuard.DEVELOPMENT_FACE_API_KEY));
    }
}
