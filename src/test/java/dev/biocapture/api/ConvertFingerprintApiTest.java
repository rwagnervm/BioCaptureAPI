package dev.biocapture.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

/** Perfil padrão: FACE_ENABLED=false, então o serviço de conversão nunca é chamado. */
@QuarkusTest
class ConvertFingerprintApiTest {
    private static final String IMAGE = Base64.getEncoder().encodeToString(new byte[] { 1, 2, 3 });

    @Test
    void rejectsEmptyRequest() {
        given()
                .contentType(ContentType.JSON)
                .body("{}")
                .when().post("/convertFingerprint")
                .then()
                .statusCode(400)
                .body("detail", containsString("A imagem em base64 é obrigatória"));
    }

    @Test
    void rejectsUnknownVersionWithoutEchoingIt() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"image\":\"" + IMAGE + "\"}")
                .when().post("/convertFingerprint?version=v1-muito-longa-para-a-coluna")
                .then()
                .statusCode(400)
                .body("detail", equalTo("Versão de conversão inválida; use v1, v2 ou v3"));
    }

    @Test
    void rejectsInvalidBase64() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"image\":\"***\"}")
                .when().post("/convertFingerprint")
                .then()
                .statusCode(400)
                .body("detail", equalTo("Base64 inválido"));
    }

    @Test
    void respectsDisabledConversionService() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"image\":\"" + IMAGE + "\"}")
                .when().post("/convertFingerprint?version=v2")
                .then()
                .statusCode(503)
                .body("detail", equalTo("Serviço de conversão está desabilitado"));
    }
}
