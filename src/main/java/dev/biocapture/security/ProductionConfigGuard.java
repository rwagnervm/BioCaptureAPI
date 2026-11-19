package dev.biocapture.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import dev.biocapture.config.FaceConfig;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Impede que a aplicação suba em modo de produção com configurações inseguras
 * (endpoints biométricos públicos ou segredos de desenvolvimento).
 */
@ApplicationScoped
public class ProductionConfigGuard {
    static final String DEVELOPMENT_FACE_API_KEY = "development-only-key";
    static final int MIN_API_KEY_LENGTH = 32;
    static final int MIN_FACE_API_KEY_LENGTH = 16;

    @ConfigProperty(name = "biocapture.security.auth-enabled")
    boolean authEnabled;

    @ConfigProperty(name = "biocapture.security.api-keys")
    Optional<List<String>> apiKeys;

    void onStart(@Observes @Priority(1) StartupEvent event, FaceConfig face) {
        if (LaunchMode.current() != LaunchMode.NORMAL) {
            return;
        }
        var oidcEnabled = ConfigProvider.getConfig()
                .getOptionalValue("quarkus.oidc.enabled", Boolean.class)
                .orElse(false);
        var problems = problems(authEnabled, oidcEnabled, apiKeys.orElse(List.of()),
                face.enabled(), face.apiKey());
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Configuração insegura para produção:\n - "
                    + String.join("\n - ", problems));
        }
    }

    static List<String> problems(
            boolean authEnabled,
            boolean oidcEnabled,
            List<String> apiKeys,
            boolean faceEnabled,
            String faceApiKey) {
        var problems = new ArrayList<String>();
        var keys = apiKeys.stream().map(String::trim).filter(key -> !key.isEmpty()).toList();
        if (!authEnabled) {
            problems.add("AUTH_ENABLED deve ser true");
        } else if (!oidcEnabled && keys.isEmpty()) {
            problems.add("defina API_KEYS e/ou OIDC_ENABLED=true para autenticar os clientes");
        }
        if (keys.stream().anyMatch(key -> key.length() < MIN_API_KEY_LENGTH)) {
            problems.add("cada valor de API_KEYS deve ter ao menos " + MIN_API_KEY_LENGTH
                    + " caracteres (ex.: openssl rand -hex 32)");
        }
        if (faceEnabled && (faceApiKey == null
                || faceApiKey.equals(DEVELOPMENT_FACE_API_KEY)
                || faceApiKey.length() < MIN_FACE_API_KEY_LENGTH)) {
            problems.add("FACE_SERVICE_API_KEY deve ser definida com um segredo próprio de ao menos "
                    + MIN_FACE_API_KEY_LENGTH + " caracteres");
        }
        return problems;
    }
}
