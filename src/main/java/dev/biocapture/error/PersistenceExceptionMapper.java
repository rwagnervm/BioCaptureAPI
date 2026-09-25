package dev.biocapture.error;

import org.hibernate.exception.ConstraintViolationException;

import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class PersistenceExceptionMapper implements ExceptionMapper<PersistenceException> {
    @Inject
    ProblemResponses problems;

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(PersistenceException exception) {
        if (hasConstraintViolation(exception)) {
            return problems.create(Response.Status.CONFLICT, "Registro conflitante", uriInfo);
        }
        return problems.create(Response.Status.INTERNAL_SERVER_ERROR, "Falha ao persistir os dados", uriInfo);
    }

    private boolean hasConstraintViolation(Throwable throwable) {
        for (var current = throwable; current != null; current = current.getCause()) {
            if (current instanceof ConstraintViolationException) {
                return true;
            }
        }
        return false;
    }
}