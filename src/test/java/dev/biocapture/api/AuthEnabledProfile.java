package dev.biocapture.api;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class AuthEnabledProfile implements QuarkusTestProfile {
    static final String API_KEY = "test-api-key-0123456789abcdef0123456789";

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "biocapture.security.auth-enabled", "true",
                "biocapture.security.api-keys", "another-key-that-is-not-used-0000000," + API_KEY,
                "quarkus.oidc.enabled", "false");
    }
}
