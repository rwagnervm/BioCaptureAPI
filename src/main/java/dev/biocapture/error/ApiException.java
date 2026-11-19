package dev.biocapture.error;

import jakarta.ws.rs.core.Response;

public class ApiException extends RuntimeException {
    /** HTTP 422: a requisição é válida, mas o conteúdo foi recusado (ex.: prova de vida não aprovada). */
    public static final Response.StatusType UNPROCESSABLE_CONTENT = new Response.StatusType() {
        @Override
        public int getStatusCode() {
            return 422;
        }

        @Override
        public Response.Status.Family getFamily() {
            return Response.Status.Family.CLIENT_ERROR;
        }

        @Override
        public String getReasonPhrase() {
            return "Unprocessable Content";
        }
    };

    private final Response.StatusType status;

    public ApiException(Response.StatusType status, String message) {
        super(message);
        this.status = status;
    }

    public Response.StatusType status() {
        return status;
    }
}
