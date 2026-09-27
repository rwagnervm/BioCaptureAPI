package dev.biocapture.biometrics;

import java.nio.ByteBuffer;
import java.util.Base64;

import com.machinezoo.sourceafis.FingerprintImage;
import com.machinezoo.sourceafis.FingerprintImageOptions;
import com.machinezoo.sourceafis.FingerprintMatcher;
import com.machinezoo.sourceafis.FingerprintTemplate;

import dev.biocapture.config.FingerprintConfig;
import dev.biocapture.error.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class FingerprintProcessor {
    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    private final FingerprintConfig config;

    public FingerprintProcessor(FingerprintConfig config) {
        this.config = config;
    }

    public byte[] decodeBase64(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw badRequest("A imagem em base64 é obrigatória");
        }
        if (encoded.length() > ((config.maxImageBytes() + 2) / 3) * 4 + 4) {
            throw tooLarge();
        }
        try {
            var sanitized = encoded.replaceAll("\\s+", "");
            return Base64.getDecoder().decode(sanitized);
        } catch (IllegalArgumentException exception) {
            throw badRequest("Base64 inválido");
        }
    }

    public ProcessedFingerprint process(byte[] imageBytes) {
        validateSize(imageBytes);
        var format = detectFormat(imageBytes);
        validateDimensions(imageBytes, format);
        try {
            var options = new FingerprintImageOptions().dpi(config.dpi());
            var template = new FingerprintTemplate(new FingerprintImage(imageBytes, options));
            return new ProcessedFingerprint(imageBytes.clone(), format, template, template.toByteArray());
        } catch (IllegalArgumentException exception) {
            throw badRequest("Imagem de impressão digital inválida ou corrompida");
        }
    }

    public FingerprintTemplate deserialize(byte[] serialized) {
        return new FingerprintTemplate(serialized);
    }

    public FingerprintMatcher matcher(FingerprintTemplate probe) {
        return new FingerprintMatcher(probe);
    }

    public double compare(FingerprintTemplate probe, FingerprintTemplate candidate) {
        return matcher(probe).match(candidate);
    }

    public double matchThreshold() {
        return config.matchThreshold();
    }

    private void validateSize(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw badRequest("A imagem é obrigatória");
        }
        if (imageBytes.length > config.maxImageBytes()) {
            throw tooLarge();
        }
    }

    private ImageFormat detectFormat(byte[] imageBytes) {
        if (startsWith(imageBytes, PNG_SIGNATURE)) {
            return ImageFormat.PNG;
        }
        if (imageBytes.length >= 2
                && Byte.toUnsignedInt(imageBytes[0]) == 0xff
                && Byte.toUnsignedInt(imageBytes[1]) == 0xa0) {
            return ImageFormat.WSQ;
        }
        throw badRequest("Formato não suportado; envie PNG ou WSQ");
    }

    private void validateDimensions(byte[] imageBytes, ImageFormat format) {
        long pixels = switch (format) {
            case PNG -> pngPixels(imageBytes);
            case WSQ -> wsqPixels(imageBytes);
        };
        if (pixels <= 0) {
            throw badRequest("Não foi possível determinar as dimensões da imagem");
        }
        if (pixels > config.maxPixels()) {
            throw tooLarge();
        }
    }

    private long pngPixels(byte[] bytes) {
        if (bytes.length < 24) {
            return -1;
        }
        var header = ByteBuffer.wrap(bytes, 16, 8);
        return (long) header.getInt() * header.getInt();
    }

    private long wsqPixels(byte[] bytes) {
        for (int index = 2; index + 10 < bytes.length; index++) {
            if (Byte.toUnsignedInt(bytes[index]) == 0xff
                    && Byte.toUnsignedInt(bytes[index + 1]) == 0xa2) {
                int height = Short.toUnsignedInt(ByteBuffer.wrap(bytes, index + 6, 2).getShort());
                int width = Short.toUnsignedInt(ByteBuffer.wrap(bytes, index + 8, 2).getShort());
                return (long) width * height;
            }
        }
        return -1;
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

    private ApiException badRequest(String message) {
        return new ApiException(Response.Status.BAD_REQUEST, message);
    }

    private ApiException tooLarge() {
        return new ApiException(Response.Status.REQUEST_ENTITY_TOO_LARGE, "Imagem excede os limites configurados");
    }
}