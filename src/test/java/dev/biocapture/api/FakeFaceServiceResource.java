package dev.biocapture.api;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

public class FakeFaceServiceResource implements QuarkusTestResourceLifecycleManager {
    private HttpServer server;

    @Override
    public Map<String, String> start() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/health", exchange -> respond(exchange, 200,
                    "{\"status\":\"ready\",\"model_id\":\"test-model\",\"provider\":\"fake\"}"));
            server.createContext("/v1/embeddings", exchange -> respond(exchange, 200, embeddingResponse()));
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

    private String embeddingResponse() {
        var vector = new StringBuilder("[1.0");
        for (int index = 1; index < 512; index++) {
            vector.append(",0.0");
        }
        return "{\"embedding\":" + vector.append(']')
                + ",\"dimension\":512,\"detection_score\":0.99,"
                + "\"model_id\":\"test-model\","
                + "\"model_digest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
                + "\"preprocessing_version\":\"test-v1\"}";
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}