package dev.biocapture.face;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.PartType;
import org.jboss.resteasy.reactive.RestForm;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@RegisterRestClient(configKey = "face-service")
@Produces(MediaType.APPLICATION_JSON)
public interface FaceServiceClient {
    @GET
    @Path("/health")
    FaceHealthResponse health();

    @POST
    @Path("/v1/embeddings")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    FaceEmbeddingResponse extract(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Correlation-ID") String correlationId,
            @RestForm("image") @PartType(MediaType.APPLICATION_OCTET_STREAM) byte[] image);

    @POST
    @Path("/{version}/wsq/encode")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    byte[] encodeWsq(
            @PathParam("version") String version,
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Correlation-ID") String correlationId,
            @RestForm("image") @PartType(MediaType.APPLICATION_OCTET_STREAM) byte[] image);
}
