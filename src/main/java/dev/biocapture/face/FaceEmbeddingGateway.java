package dev.biocapture.face;

import java.util.UUID;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.MDC;

import dev.biocapture.config.FaceConfig;
import dev.biocapture.error.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class FaceEmbeddingGateway {
    private final FaceServiceClient client;
    private final FaceConfig config;

    public FaceEmbeddingGateway(@RestClient FaceServiceClient client, FaceConfig config) {
        this.client = client;
        this.config = config;
    }

    public ValidatedFaceEmbedding extract(byte[] image) {
        if (!config.enabled()) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Reconhecimento facial está desabilitado");
        }
        if (image == null || image.length == 0) {
            throw new ApiException(Response.Status.BAD_REQUEST, "A imagem facial é obrigatória");
        }
        if (image.length > config.maxImageBytes()) {
            throw new ApiException(Response.Status.REQUEST_ENTITY_TOO_LARGE,
                    "Imagem facial excede o limite configurado");
        }

        try {
            var response = client.extract(
                    "Bearer " + config.apiKey(),
                    correlationId(),
                    image);
            return validate(response);
        } catch (WebApplicationException exception) {
            var status = exception.getResponse().getStatus();
            if (status == 400 || status == 413 || status == 415) {
                throw new ApiException(Response.Status.fromStatusCode(status), "Imagem facial rejeitada");
            }
            throw new ApiException(Response.Status.BAD_GATEWAY, "Serviço facial retornou resposta inválida");
        } catch (ProcessingException exception) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Serviço facial indisponível");
        }
    }

    public boolean ready() {
        if (!config.enabled()) {
            return true;
        }
        try {
            var health = client.health();
            return health != null
                    && "ready".equals(health.status())
                    && config.modelId().equals(health.modelId());
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private ValidatedFaceEmbedding validate(FaceEmbeddingResponse response) {
        if (response == null || response.embedding() == null) {
            throw badGateway();
        }
        if (response.dimension() != config.embeddingDimension()
                || response.embedding().length != config.embeddingDimension()) {
            throw badGateway();
        }
        if (!config.modelId().equals(response.modelId())
                || !config.modelDigest().equalsIgnoreCase(response.modelDigest())
                || !config.preprocessingVersion().equals(response.preprocessingVersion())) {
            throw badGateway();
        }
        double squaredNorm = 0;
        for (float value : response.embedding()) {
            if (!Float.isFinite(value)) {
                throw badGateway();
            }
            squaredNorm += (double) value * value;
        }
        var norm = Math.sqrt(squaredNorm);
        if (Math.abs(norm - 1.0) > config.normTolerance()) {
            throw badGateway();
        }
        if (!Double.isFinite(response.detectionScore())
                || response.detectionScore() < 0
                || response.detectionScore() > 1) {
            throw badGateway();
        }
        return new ValidatedFaceEmbedding(response.embedding(), response.detectionScore());
    }

    private ApiException badGateway() {
        return new ApiException(Response.Status.BAD_GATEWAY, "Contrato do embedding facial é inválido");
    }

    private String correlationId() {
        var value = MDC.get("correlationId");
        return value == null ? UUID.randomUUID().toString() : value.toString();
    }
}