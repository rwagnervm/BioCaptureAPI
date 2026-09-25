package dev.biocapture.error;

import dev.biocapture.api.dto.ProblemDetails;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

@ApplicationScoped
public class ProblemResponses {
    public Response create(Response.StatusType status, String detail, UriInfo uriInfo) {
        var body = new ProblemDetails(
                "about:blank",
                status.getReasonPhrase(),
                status.getStatusCode(),
                detail,
                uriInfo == null ? null : uriInfo.getRequestUri().getPath());
        return Response.status(status)
                .type("application/problem+json")
                .entity(body)
                .build();
    }
}