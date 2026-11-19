package dev.biocapture.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "biocapture.face")
public interface FaceConfig {
    boolean enabled();

    String apiKey();

    String modelId();

    String modelDigest();

    String preprocessingVersion();

    int embeddingDimension();

    double normTolerance();

    double matchThreshold();

    long maxImageBytes();

    long maxPixels();

    Liveness liveness();

    Quality quality();

    /** Pose e qualidade medidas pelo face-service em toda imagem facial; fora dos limites, 422. */
    interface Quality {
        /** Exige pose e qualidade em toda imagem; sem elas (serviço antigo) responde 503. */
        @WithDefault("true")
        boolean enabled();

        /** Giro máximo para os lados, em graus. */
        @WithDefault("30")
        double maxYaw();

        /** Inclinação máxima para cima/baixo, em graus. */
        @WithDefault("30")
        double maxPitch();

        /** Inclinação lateral máxima, em graus (o alinhamento já compensa parte dela). */
        @WithDefault("30")
        double maxRoll();

        /** Lado menor mínimo do rosto detectado, em pixels. */
        @WithDefault("80")
        int minFaceSize();

        /** Nitidez mínima (variância do Laplaciano no rosto normalizado 112x112). */
        @WithDefault("40")
        double minSharpness();

        @WithDefault("40")
        double minBrightness();

        @WithDefault("220")
        double maxBrightness();
    }

    /** Prova de vida passiva calculada pelo face-service em toda imagem facial. */
    interface Liveness {
        /** Exige o score em toda imagem; sem score (serviço com a prova de vida desligada) responde 503. */
        @WithDefault("true")
        boolean required();

        /** Score mínimo (probabilidade de rosto real, 0..1); abaixo dele a imagem é recusada com 422. */
        @WithDefault("0.5")
        double minScore();
    }
}