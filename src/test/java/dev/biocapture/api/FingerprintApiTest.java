package dev.biocapture.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.io.IOException;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import dev.biocapture.cache.TemplateCache;
import dev.biocapture.persistence.FingerprintRepository;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;

@QuarkusTest
class FingerprintApiTest {
    private static final String WSQ = readBase64("/fixtures/probe.wsq");
    private static final String PNG = readBase64("/fixtures/face.png");

    @Inject
    TemplateCache cache;

    @Inject
    FingerprintRepository fingerprints;

    @Test
    void compareAcceptsJsonAndMultipartForSupportedFormats() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"probe\":\"" + WSQ + "\",\"candidate\":\"" + WSQ + "\"}")
                .when().post("/compareFingerprint")
                .then()
                .statusCode(200)
                .body("score", greaterThan(40.0f));

        given()
                .multiPart("probe", "probe.png", Base64.getDecoder().decode(PNG), "image/png")
                .multiPart("candidate", "candidate.png", Base64.getDecoder().decode(PNG), "image/png")
                .when().post("/compareFingerprint")
                .then()
                .statusCode(200)
                .body("score", greaterThan(40.0f));
    }

    @Test
    void registerMergesFingerprintsAndSearchReturnsOrderedMatches() {
        given()
                .contentType(ContentType.JSON)
                .body(registerBody(null, 8))
                .when().post("/register")
                .then()
                .statusCode(201)
                .body("identifier", equalTo("functional-test-person"))
                .body("created", equalTo(true));

        given()
                .contentType(ContentType.JSON)
                .body(registerBody("Functional Test", 2))
                .when().post("/register")
                .then()
                .statusCode(200)
                .body("created", equalTo(false));

        given()
                .contentType(ContentType.JSON)
                .body(registerBody("   ", 3))
                .when().post("/register")
                .then()
                .statusCode(200)
                .body("created", equalTo(false));

        given()
                .contentType(ContentType.JSON)
                .body("{\"base64\":\"" + WSQ + "\"}")
                .when().post("/searchFingerprint")
                .then()
                .statusCode(200)
                .body("matches", hasSize(3))
                .body("matches[0].identifier", equalTo("functional-test-person"))
                .body("matches[0].name", equalTo("Functional Test"))
                .body("matches[0].position", equalTo(2))
                .body("matches[1].position", equalTo(3))
                .body("matches[2].position", equalTo(8))
                .body("matches[0].score", greaterThan(40.0f));

        given()
                .contentType(ContentType.JSON)
                .body("{\"base64\":\"" + WSQ + "\"}")
                .when().post("/searchFingerprint?limit=1")
                .then()
                .statusCode(200)
                .body("matches", hasSize(1))
                .body("matches[0].position", equalTo(2));

        given()
                .contentType(ContentType.JSON)
                .body("{\"base64\":\"" + WSQ + "\"}")
                .when().post("/searchFingerprint?limit=0")
                .then()
                .statusCode(400);

        org.junit.jupiter.api.Assertions.assertEquals(fingerprints.count(), cache.size());
    }

    @Test
    void searchReturnsEmptyArrayWhenCacheIsEmpty() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"base64\":\"" + PNG + "\"}")
                .when().post("/searchFingerprint")
                .then()
                .statusCode(200)
                .body("matches", not(nullValue()));
    }

    @Test
    void invalidInputUsesProblemDetails() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"probe\":\"invalid\",\"candidate\":\"invalid\"}")
                .when().post("/compareFingerprint")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400))
                .body("detail", not(empty()));
    }

    private static String registerBody(String name, int position) {
        var nameProperty = name == null ? "" : ",\"name\":\"" + name + "\"";
        return "{\"identifier\":\"functional-test-person\"" + nameProperty
                + ",\"fingerprints\":[{\"position\":" + position + ",\"base64\":\"" + WSQ + "\"}]}";
    }

    private static String readBase64(String path) {
        try (var stream = FingerprintApiTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Fixture não encontrada: " + path);
            }
            return Base64.getEncoder().encodeToString(stream.readAllBytes());
        } catch (IOException exception) {
            throw new IllegalStateException("Não foi possível ler a fixture", exception);
        }
    }
}
