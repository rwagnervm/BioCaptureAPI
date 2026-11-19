package dev.biocapture.biometrics;

import dev.biocapture.error.ApiException;
import jakarta.ws.rs.core.Response;

/** Algoritmos de conversão para WSQ expostos pelo serviço de biometria. */
public enum WsqVersion {
    /** Limiarização adaptativa. */
    V1("v1"),
    /** Realce de cristas com filtros de Gabor. */
    V2("v2"),
    /** Neurotechnology VeriFinger SDK. */
    V3("v3");

    private final String code;

    WsqVersion(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static WsqVersion parse(String value) {
        if (value == null || value.isBlank()) {
            return V1;
        }
        for (var version : values()) {
            if (version.code.equalsIgnoreCase(value.trim())) {
                return version;
            }
        }
        throw new ApiException(Response.Status.BAD_REQUEST, "Versão de conversão inválida; use v1, v2 ou v3");
    }
}
