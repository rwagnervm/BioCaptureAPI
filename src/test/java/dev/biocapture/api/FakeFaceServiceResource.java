package dev.biocapture.api;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

public class FakeFaceServiceResource implements QuarkusTestResourceLifecycleManager {
    static final byte[] WSQ = { (byte) 0xff, (byte) 0xa0, 0x01, 0x02 };
    /** Imagens com estes marcadores simulam uma foto de tela e um rosto que o detector de vivacidade não acha. */
    static final String SPOOF_MARKER = "SPOOF";
    static final String NO_LIVENESS_FACE_MARKER = "NOLIVE";
    /** Rosto de perfil (yaw 45°) e imagem desfocada e escura. */
    static final String PROFILE_MARKER = "PROFILE";
    static final String BLURRY_DARK_MARKER = "BLURRYDARK";
    /** PNG mínimo devolvido como rosto normalizado. */
    static final byte[] ALIGNED_PNG = {
            (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 'A', 'L', 'I', 'G', 'N' };
    static volatile String lastWsqCorrelationId;

    private HttpServer server;

    @Override
    public Map<String, String> start() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/health", exchange -> respond(exchange, 200,
                    "{\"status\":\"ready\",\"model_id\":\"test-model\",\"provider\":\"fake\","
                            + "\"liveness_model\":\"fake-liveness\"}"));
            server.createContext("/v1/embeddings", exchange -> {
                var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
                if (body.contains(NO_LIVENESS_FACE_MARKER)) {
                    respond(exchange, 422, "{\"detail\":\"Face not found by the liveness detector\"}");
                } else {
                    respond(exchange, 200, embeddingResponse(
                            body.contains(SPOOF_MARKER) ? 0.07 : 0.93,
                            body.contains(PROFILE_MARKER) ? 45.0 : 4.5,
                            body.contains(BLURRY_DARK_MARKER)));
                }
            });
            server.createContext("/v1/wsq/encode", exchange -> {
                lastWsqCorrelationId = exchange.getRequestHeaders().getFirst("X-Correlation-ID");
                respondBytes(exchange, 200, WSQ);
            });
            server.createContext("/v2/wsq/encode", exchange -> respond(exchange, 400,
                    "{\"detail\":\"Fingerprint preprocessing failed\"}"));
            server.createContext("/v3/wsq/encode", exchange -> respond(exchange, 503,
                    "{\"detail\":\"WSQ encoder v3 is unavailable\"}"));
            server.start();
            return Map.of("quarkus.rest-client.face-service.url",
                    "http://localhost:" + server.getAddress().getPort());
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String embeddingResponse(double liveness, double yaw, boolean blurryDark) {
        var vector = new StringBuilder("[1.0");
        for (int index = 1; index < 512; index++) {
            vector.append(",0.0");
        }
        return "{\"embedding\":" + vector.append(']')
                + ",\"dimension\":512,\"detection_score\":0.99,"
                + "\"model_id\":\"test-model\","
                + "\"model_digest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
                + "\"preprocessing_version\":\"test-v1\","
                + "\"liveness_score\":" + liveness + ",\"liveness_model\":\"fake-liveness\","
                + "\"quality\":{\"face_box\":{\"x\":10,\"y\":20,\"width\":300,\"height\":400},"
                + "\"image_width\":640,\"image_height\":800,"
                + "\"pose\":{\"yaw\":" + yaw + ",\"pitch\":-3.0,\"roll\":1.5},"
                + "\"sharpness\":" + (blurryDark ? 12.0 : 350.0) + ",\"brightness\":" + (blurryDark ? 20.0 : 120.0) + "},"
                + "\"aligned_face\":\"" + java.util.Base64.getEncoder().encodeToString(ALIGNED_PNG) + "\"}";
    }

    private void respondBytes(HttpExchange exchange, int status, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}