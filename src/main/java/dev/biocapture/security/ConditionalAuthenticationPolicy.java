package dev.biocapture.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Optional;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.smallrye.mutiny.Uni;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Protege os endpoints biométricos quando {@code biocapture.security.auth-enabled=true}.
 * Aceita uma API key válida no header {@value #API_KEY_HEADER} ou uma identidade
 * autenticada pelo Quarkus (Bearer JWT via OIDC, quando habilitado).
 */
@ApplicationScoped
public class ConditionalAuthenticationPolicy implements HttpSecurityPolicy {
    public static final String API_KEY_HEADER = "X-API-Key";

    private final boolean enabled;
    private final List<byte[]> apiKeyDigests;

    public ConditionalAuthenticationPolicy(
            @ConfigProperty(name = "biocapture.security.auth-enabled") boolean enabled,
            @ConfigProperty(name = "biocapture.security.api-keys") Optional<List<String>> apiKeys) {
        this.enabled = enabled;
        this.apiKeyDigests = apiKeys.orElse(List.of()).stream()
                .map(String::trim)
                .filter(key -> !key.isEmpty())
                .map(ConditionalAuthenticationPolicy::sha256)
                .toList();
    }

    @Override
    public String name() {
        return "biocapture";
    }

    @Override
    public Uni<CheckResult> checkPermission(
            RoutingContext request,
            Uni<SecurityIdentity> identity,
            AuthorizationRequestContext context) {
        if (!enabled) {
            return CheckResult.permit();
        }
        var suppliedKey = request.request().getHeader(API_KEY_HEADER);
        if (suppliedKey != null) {
            if (isValidApiKey(suppliedKey)) {
                return CheckResult.permit();
            }
            return Uni.createFrom().item(deny(request));
        }
        return identity.map(current -> current.isAnonymous() ? deny(request) : new CheckResult(true, current));
    }

    boolean isValidApiKey(String supplied) {
        // Compara digests de tamanho fixo e percorre todas as chaves para não vazar
        // tamanho nem posição da chave por diferença de tempo.
        var candidate = sha256(supplied);
        var valid = false;
        for (var digest : apiKeyDigests) {
            valid |= MessageDigest.isEqual(candidate, digest);
        }
        return valid;
    }

    private CheckResult deny(RoutingContext request) {
        if (!request.response().ended()) {
            var body = new JsonObject()
                    .put("type", "about:blank")
                    .put("title", "Unauthorized")
                    .put("status", 401)
                    .put("detail", "Autenticação obrigatória")
                    .put("instance", request.request().path());
            request.response()
                    .setStatusCode(401)
                    .putHeader("Content-Type", "application/problem+json")
                    .end(body.encode());
        }
        return CheckResult.DENY;
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
