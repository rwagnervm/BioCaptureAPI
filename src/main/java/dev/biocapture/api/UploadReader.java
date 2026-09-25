package dev.biocapture.api;

import java.io.IOException;
import java.nio.file.Files;

import org.jboss.resteasy.reactive.multipart.FileUpload;

import dev.biocapture.config.FingerprintConfig;
import dev.biocapture.error.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class UploadReader {
    private final FingerprintConfig config;

    public UploadReader(FingerprintConfig config) {
        this.config = config;
    }

    public byte[] read(FileUpload upload, String field) {
        return read(upload, field, config.maxImageBytes());
    }

    public byte[] read(FileUpload upload, String field, long maxBytes) {
        if (upload == null) {
            throw new ApiException(Response.Status.BAD_REQUEST, "Parte multipart '" + field + "' é obrigatória");
        }
        try {
            if (Files.size(upload.uploadedFile()) > maxBytes) {
                throw new ApiException(
                        Response.Status.REQUEST_ENTITY_TOO_LARGE,
                        "Parte multipart '" + field + "' excede o limite configurado");
            }
            return Files.readAllBytes(upload.uploadedFile());
        } catch (IOException exception) {
            throw new ApiException(Response.Status.BAD_REQUEST,
                    "Não foi possível ler a parte multipart '" + field + "'");
        }
    }
}