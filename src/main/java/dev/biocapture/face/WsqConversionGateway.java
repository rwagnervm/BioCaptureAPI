package dev.biocapture.face;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.biocapture.biometrics.WsqVersion;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.error.ApiException;
import dev.biocapture.observability.CorrelationFilter;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

/** Converte imagens de impressão digital para WSQ usando o serviço Python. */
@ApplicationScoped
public class WsqConversionGateway {
    private final FaceServiceClient client;
    private final FaceConfig config;

    public WsqConversionGateway(@RestClient FaceServiceClient client, FaceConfig config) {
        this.client = client;
        this.config = config;
    }

    public byte[] encode(byte[] image, WsqVersion version) {
        if (!config.enabled()) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Serviço de conversão está desabilitado");
        }
        byte[] wsq;
        try {
            wsq = client.encodeWsq(
                    version.code(),
                    "Bearer " + config.apiKey(),
                    CorrelationFilter.currentOrNew(),
                    image);
        } catch (WebApplicationException exception) {
            throw mapStatus(exception.getResponse().getStatus(), version);
        } catch (ProcessingException exception) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE, "Serviço de conversão indisponível");
        }
        if (!isWsq(wsq)) {
            throw new ApiException(Response.Status.BAD_GATEWAY, "Serviço de conversão retornou resposta inválida");
        }
        return wsq;
    }

    private ApiException mapStatus(int status, WsqVersion version) {
        return switch (status) {
            case 400, 413, 415 -> new ApiException(Response.Status.fromStatusCode(status),
                    "Imagem de impressão digital rejeitada pelo serviço de conversão");
            case 503 -> new ApiException(Response.Status.SERVICE_UNAVAILABLE,
                    "Conversor WSQ " + version.code() + " indisponível");
            default -> new ApiException(Response.Status.BAD_GATEWAY,
                    "Serviço de conversão retornou resposta inválida");
        };
    }

    private boolean isWsq(byte[] bytes) {
        // Todo arquivo WSQ começa com o marcador SOI 0xFFA0.
        return bytes != null
                && bytes.length > 2
                && Byte.toUnsignedInt(bytes[0]) == 0xff
                && Byte.toUnsignedInt(bytes[1]) == 0xa0;
    }
}
