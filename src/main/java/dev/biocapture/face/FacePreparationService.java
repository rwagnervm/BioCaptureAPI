package dev.biocapture.face;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

import dev.biocapture.api.dto.FaceInput;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.error.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class FacePreparationService {
    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    private final FaceEmbeddingGateway gateway;
    private final FaceConfig config;

    public FacePreparationService(FaceEmbeddingGateway gateway, FaceConfig config) {
        this.gateway = gateway;
        this.config = config;
    }

    public PreparedFace prepare(FaceInput input) {
        if (input == null) {
            return null;
        }
        var image = decode(input.base64());
        var format = detectFormat(image);
        return new PreparedFace(image, format, sha256(image), gateway.extract(image));
    }

    public byte[] decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw badRequest("A imagem facial em base64 é obrigatória");
        }
        if (encoded.length() > ((config.maxImageBytes() + 2) / 3) * 4 + 4) {
            throw tooLarge();
        }
        try {
            var sanitized = encoded.replaceAll("\\s+", "");
            var bytes = Base64.getDecoder().decode(sanitized);
            if (bytes.length > config.maxImageBytes()) {
                throw tooLarge();
            }
            return bytes;
        } catch (IllegalArgumentException exception) {
            throw badRequest("Base64 facial inválido");
        }
    }

    public String detectFormat(byte[] image) {
        if (startsWith(image, PNG_SIGNATURE)) {
            return "png";
        }
        if (image.length >= 3
                && Byte.toUnsignedInt(image[0]) == 0xff
                && Byte.toUnsignedInt(image[1]) == 0xd8
                && Byte.toUnsignedInt(image[2]) == 0xff) {
            return "jpeg";
        }
        throw badRequest("Formato facial não suportado; envie PNG ou JPEG");
    }

    private String sha256(byte[] image) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }

    private boolean startsWith(byte[] bytes, byte[] signature) {
        if (bytes.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (bytes[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }

    private ApiException badRequest(String detail) {
        return new ApiException(Response.Status.BAD_REQUEST, detail);
    }

    private ApiException tooLarge() {
        return new ApiException(Response.Status.REQUEST_ENTITY_TOO_LARGE, "Imagem facial excede o limite configurado");
    }
}