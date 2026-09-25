package dev.biocapture.api;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class AuthEnabledProfile implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "biocapture.security.auth-enabled", "true",
                "quarkus.oidc.enabled", "false");
    }
}