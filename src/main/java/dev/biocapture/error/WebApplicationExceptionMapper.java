package dev.biocapture.error;

import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class WebApplicationExceptionMapper implements ExceptionMapper<WebApplicationException> {
    @Inject
    ProblemResponses problems;

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(WebApplicationException exception) {
        var status = exception.getResponse().getStatusInfo();
        var detail = status.getStatusCode() >= 500 ? "Falha interna inesperada" : status.getReasonPhrase();
        return problems.create(status, detail, uriInfo);
    }
}