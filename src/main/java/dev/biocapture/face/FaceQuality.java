package dev.biocapture.face;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Pose da cabeça e métricas de qualidade medidas pelo face-service.
 *
 * @param sharpness  variância do Laplaciano do rosto normalizado 112x112 (maior = mais nítido)
 * @param brightness média de cinza do rosto normalizado 112x112 (0..255)
 */
public record FaceQuality(
        @JsonProperty("face_box") Box faceBox,
        @JsonProperty("image_width") int imageWidth,
        @JsonProperty("image_height") int imageHeight,
        Pose pose,
        double sharpness,
        double brightness) {

    /** Ângulos em graus: yaw gira para os lados, pitch para cima/baixo, roll inclina. */
    public record Pose(double yaw, double pitch, double roll) {
    }

    public record Box(int x, int y, int width, int height) {
    }

    boolean isConsistent() {
        return faceBox != null && pose != null
                && imageWidth > 0 && imageHeight > 0
                && faceBox.width() > 0 && faceBox.height() > 0
                && Double.isFinite(pose.yaw()) && Double.isFinite(pose.pitch()) && Double.isFinite(pose.roll())
                && Double.isFinite(sharpness) && sharpness >= 0
                && Double.isFinite(brightness) && brightness >= 0 && brightness <= 255;
    }

    /** Lado menor do rosto detectado, em pixels. */
    public int faceSize() {
        return Math.min(faceBox.width(), faceBox.height());
    }
}
