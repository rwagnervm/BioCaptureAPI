package dev.biocapture.observability;

import java.io.IOException;
import java.util.UUID;

import org.jboss.logging.MDC;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;

@Provider
@Priority(Priorities.HEADER_DECORATOR)
public class CorrelationFilter implements ContainerRequestFilter, ContainerResponseFilter {
    public static final String HEADER = "X-Correlation-ID";
    private static final String MDC_KEY = "correlationId";
    private static final String PROPERTY = CorrelationFilter.class.getName() + ".id";

    /** Correlation ID da requisição atual, ou um novo quando chamado fora de uma requisição. */
    public static String currentOrNew() {
        var value = MDC.get(MDC_KEY);
        return value == null ? UUID.randomUUID().toString() : value.toString();
    }

    @Override
    public void filter(ContainerRequestContext context) throws IOException {
        var supplied = context.getHeaderString(HEADER);
        var correlationId = supplied == null || supplied.isBlank() || supplied.length() > 100
                ? UUID.randomUUID().toString()
                : supplied;
        context.setProperty(PROPERTY, correlationId);
        MDC.put(MDC_KEY, correlationId);
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        var correlationId = request.getProperty(PROPERTY);
        if (correlationId != null) {
            response.getHeaders().putSingle(HEADER, correlationId.toString());
        }
        MDC.remove(MDC_KEY);
    }
}