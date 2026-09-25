package dev.biocapture.security;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class ConditionalAuthenticationPolicy implements HttpSecurityPolicy {
    @ConfigProperty(name = "biocapture.security.auth-enabled")
    boolean enabled;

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
        return identity.map(current -> {
            if (!current.isAnonymous()) {
                return new CheckResult(true, current);
            }
            if (!request.response().ended()) {
                var path = request.request().path();
                var body = "{\"type\":\"about:blank\",\"title\":\"Unauthorized\","
                        + "\"status\":401,\"detail\":\"Autenticação obrigatória\","
                        + "\"instance\":\"" + path + "\"}";
                request.response()
                        .setStatusCode(401)
                        .putHeader("Content-Type", "application/problem+json")
                        .end(body);
            }
            return CheckResult.DENY;
        });
    }
}