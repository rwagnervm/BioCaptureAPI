package dev.biocapture.face;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Locale;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.biocapture.config.FaceConfig;
import dev.biocapture.error.ApiException;
import dev.biocapture.observability.CorrelationFilter;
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
                    CorrelationFilter.currentOrNew(),
                    image);
            return validate(response);
        } catch (WebApplicationException exception) {
            var status = exception.getResponse().getStatus();
            if (status == 422) {
                throw new ApiException(ApiException.UNPROCESSABLE_CONTENT,
                        "Prova de vida não pôde ser avaliada: rosto não localizado com clareza");
            }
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
                    && config.modelId().equals(health.modelId())
                    // Com a prova de vida exigida, o serviço sem o modelo de vivacidade não está pronto.
                    && (!config.liveness().required() || health.livenessModel() != null);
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
        var liveness = response.livenessScore();
        if (liveness != null && (!Double.isFinite(liveness) || liveness < 0 || liveness > 1)) {
            throw badGateway();
        }
        var quality = response.quality();
        if (quality != null && !quality.isConsistent()) {
            throw badGateway();
        }
        var alignedFace = decodeAlignedFace(response.alignedFace());
        // Qualidade antes da prova de vida: rosto virado ou escuro também derruba o score de vivacidade,
        // e a mensagem de qualidade diz ao usuário o que corrigir.
        checkQuality(quality, alignedFace);
        checkLiveness(liveness);
        return new ValidatedFaceEmbedding(
                response.embedding(), response.detectionScore(), liveness, quality, alignedFace);
    }

    private byte[] decodeAlignedFace(String encoded) {
        if (encoded == null) {
            return null;
        }
        try {
            var bytes = Base64.getDecoder().decode(encoded);
            var png = bytes.length > 8
                    && Byte.toUnsignedInt(bytes[0]) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            if (!png) {
                throw badGateway();
            }
            return bytes;
        } catch (IllegalArgumentException exception) {
            throw badGateway();
        }
    }

    /** Recusa rosto virado, pequeno, desfocado, escuro ou estourado, dizendo o que corrigir. */
    private void checkQuality(FaceQuality quality, byte[] alignedFace) {
        var rule = config.quality();
        if (!rule.enabled()) {
            return;
        }
        if (quality == null || alignedFace == null) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE,
                    "Avaliação de qualidade facial indisponível no serviço facial");
        }
        var problems = new ArrayList<String>();
        var pose = quality.pose();
        if (Math.abs(pose.yaw()) > rule.maxYaw()) {
            problems.add(format("rosto virado para o lado (%.0f°; máximo %.0f°): olhe de frente para a câmera",
                    pose.yaw(), rule.maxYaw()));
        }
        if (Math.abs(pose.pitch()) > rule.maxPitch()) {
            problems.add(format("rosto inclinado para cima ou para baixo (%.0f°; máximo %.0f°): mantenha a cabeça reta",
                    pose.pitch(), rule.maxPitch()));
        }
        if (Math.abs(pose.roll()) > rule.maxRoll()) {
            problems.add(format("cabeça inclinada para o lado (%.0f°; máximo %.0f°): mantenha a cabeça reta",
                    pose.roll(), rule.maxRoll()));
        }
        if (quality.faceSize() < rule.minFaceSize()) {
            problems.add(format("rosto pequeno na imagem (%d px; mínimo %d px): aproxime a câmera",
                    quality.faceSize(), rule.minFaceSize()));
        }
        if (quality.sharpness() < rule.minSharpness()) {
            problems.add(format("imagem desfocada (nitidez %.0f; mínimo %.0f): segure a câmera parada",
                    quality.sharpness(), rule.minSharpness()));
        }
        if (quality.brightness() < rule.minBrightness()) {
            problems.add(format("imagem escura (brilho %.0f; mínimo %.0f): melhore a iluminação",
                    quality.brightness(), rule.minBrightness()));
        } else if (quality.brightness() > rule.maxBrightness()) {
            problems.add(format("imagem clara demais (brilho %.0f; máximo %.0f): evite luz direta no rosto",
                    quality.brightness(), rule.maxBrightness()));
        }
        if (!problems.isEmpty()) {
            throw new ApiException(ApiException.UNPROCESSABLE_CONTENT,
                    "Qualidade facial insuficiente: " + String.join("; ", problems));
        }
    }

    private static String format(String pattern, Object... args) {
        return String.format(Locale.ROOT, pattern, args);
    }

    /** Recusa a imagem quando a prova de vida passiva não atinge o mínimo configurado. */
    private void checkLiveness(Double score) {
        var rule = config.liveness();
        if (!rule.required()) {
            return;
        }
        if (score == null) {
            throw new ApiException(Response.Status.SERVICE_UNAVAILABLE,
                    "Prova de vida indisponível no serviço facial");
        }
        if (score < rule.minScore()) {
            throw new ApiException(ApiException.UNPROCESSABLE_CONTENT, String.format(Locale.ROOT,
                    "Prova de vida não aprovada: a imagem parece ser foto de foto ou de tela (score %.2f; mínimo %.2f)",
                    score, rule.minScore()));
        }
    }

    private ApiException badGateway() {
        return new ApiException(Response.Status.BAD_GATEWAY, "Contrato do embedding facial é inválido");
    }
}