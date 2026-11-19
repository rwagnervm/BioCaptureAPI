package dev.biocapture.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.notNullValue;

import java.sql.SQLException;
import java.util.Base64;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;

@QuarkusTest
@TestProfile(FaceEnabledProfile.class)
@QuarkusTestResource(FakeFaceServiceResource.class)
class FaceApiTest {
        private static final String DIGEST = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        private static final String PNG = Base64.getEncoder().encodeToString(new byte[] {
                        (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
        });

        /** PNG válido no cabeçalho com um marcador que o face-service falso reconhece. */
        private static String pngWith(String marker) {
                var bytes = new java.io.ByteArrayOutputStream();
                bytes.writeBytes(Base64.getDecoder().decode(PNG));
                bytes.writeBytes(marker.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                return Base64.getEncoder().encodeToString(bytes.toByteArray());
        }

        @Inject
        DataSource dataSource;

        @BeforeEach
        void configureContract() throws SQLException {
                try (var connection = dataSource.getConnection()) {
                        try (var cleanup = connection.createStatement()) {
                                cleanup.executeUpdate("DELETE FROM faces");
                                cleanup.executeUpdate("DELETE FROM people");
                                cleanup.executeUpdate(
                                                "UPDATE face_model_contracts SET active = FALSE WHERE active = TRUE");
                        }
                        try (var statement = connection.prepareStatement(
                                        """
                                                        INSERT INTO face_model_contracts
                                                            (purpose, model_id, model_digest, preprocessing_version, embedding_dimension, active)
                                                        VALUES ('identification', 'test-model', ?, 'test-v1', 512, TRUE)
                                                        ON CONFLICT (model_id, model_digest, preprocessing_version)
                                                        DO UPDATE SET active = TRUE
                                                        """)) {
                                statement.setString(1, DIGEST);
                                statement.executeUpdate();
                        }
                }
        }

        @Test
        void convertFingerprintForwardsCorrelationIdAndMapsServiceErrors() {
                var body = "{\"image\":\"" + PNG + "\"}";
                given()
                                .contentType(ContentType.JSON)
                                .header("X-Correlation-ID", "convert-test-1")
                                .body(body)
                                .when().post("/convertFingerprint")
                                .then()
                                .statusCode(200)
                                .body("wsqImage", equalTo(Base64.getEncoder()
                                                .encodeToString(FakeFaceServiceResource.WSQ)));
                org.junit.jupiter.api.Assertions.assertEquals(
                                "convert-test-1", FakeFaceServiceResource.lastWsqCorrelationId);

                given()
                                .contentType(ContentType.JSON)
                                .body(body)
                                .when().post("/convertFingerprint?version=V2")
                                .then()
                                .statusCode(400)
                                .body("detail", containsString("rejeitada"));

                given()
                                .contentType(ContentType.JSON)
                                .body(body)
                                .when().post("/convertFingerprint?version=v3")
                                .then()
                                .statusCode(503)
                                .body("detail", equalTo("Conversor WSQ v3 indisponível"));
        }

        @Test
        void registerFaceOnlyAndFindClosestFace() {
                var register = given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"face-person\",\"name\":\"Face Person\","
                                                + "\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(201)
                                .body("positions.size()", equalTo(0))
                                .body("faceId", notNullValue())
                                .extract().response();

                given()
                                .contentType(ContentType.JSON)
                                .body("{\"base64\":\"" + PNG + "\"}")
                                .when().post("/searchFace")
                                .then()
                                .statusCode(200)
                                .body("matched", equalTo(true))
                                .body("identifier", equalTo("face-person"))
                                .body("score", greaterThan(0.99f))
                                .body("faceId", equalTo(register.jsonPath().getInt("faceId")));
        }

        @Test
        void compareFaceAcceptsJsonAndMultipart() {
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"probe\":\"" + PNG + "\",\"candidate\":\"" + PNG + "\"}")
                                .when().post("/compareFace")
                                .then()
                                .statusCode(200)
                                .body("matched", equalTo(true))
                                .body("score", greaterThan(0.99f));

                given()
                                .multiPart("probe", "probe.png", Base64.getDecoder().decode(PNG), "image/png")
                                .multiPart("candidate", "candidate.png", Base64.getDecoder().decode(PNG), "image/png")
                                .when().post("/compareFace")
                                .then()
                                .statusCode(200)
                                .body("matched", equalTo(true))
                                .body("score", greaterThan(0.99f));
        }

        @Test
        void rejectsRegisterWithoutAnyBiometricData() {
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"no-biometric\"}")
                                .when().post("/register")
                                .then()
                                .statusCode(400);
        }

        @Test
        void rollsBackPersonWhenFacialPersistenceFails() throws SQLException {
                try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
                        statement.executeUpdate("UPDATE face_model_contracts SET active = FALSE");
                }

                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"rolled-back-person\","
                                                + "\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(503);

                try (var connection = dataSource.getConnection();
                                var statement = connection.prepareStatement(
                                                "SELECT count(*) FROM people WHERE public_identifier = ?")) {
                        statement.setString(1, "rolled-back-person");
                        try (var result = statement.executeQuery()) {
                                result.next();
                                org.junit.jupiter.api.Assertions.assertEquals(0, result.getLong(1));
                        }
                }
        }

        @Test
        void rejectsDuplicateFaceRegistration() {
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"dup-face-person-1\",\"name\":\"Person 1\","
                                                + "\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(201);

                // Tentativa de cadastrar a mesma face para outra pessoa
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"dup-face-person-2\",\"name\":\"Person 2\","
                                                + "\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(409)
                                .body("detail", containsString("Face"));

                // Tentativa de cadastrar a mesma face novamente para a mesma pessoa
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"dup-face-person-1\",\"name\":\"Person 1\","
                                                + "\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(409)
                                .body("detail", containsString("Face"));
        }

        @Test
        void rejectsSpoofedFaceOnRegisterSearchAndCompare() {
                var spoof = pngWith(FakeFaceServiceResource.SPOOF_MARKER);
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"spoof-person\",\"face\":{\"base64\":\"" + spoof + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(422)
                                .body("title", equalTo("Unprocessable Content"))
                                .body("detail", containsString("Prova de vida não aprovada"))
                                .body("detail", containsString("score 0.07; mínimo 0.50"));

                given()
                                .contentType(ContentType.JSON)
                                .body("{\"base64\":\"" + spoof + "\"}")
                                .when().post("/searchFace")
                                .then()
                                .statusCode(422)
                                .body("detail", containsString("Prova de vida não aprovada"));

                // Na comparação, basta uma das duas imagens falhar.
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"probe\":\"" + PNG + "\",\"candidate\":\"" + spoof + "\"}")
                                .when().post("/compareFace")
                                .then()
                                .statusCode(422);
        }

        @Test
        void livenessThatCannotFindTheFaceIsRejected() {
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"base64\":\"" + pngWith(FakeFaceServiceResource.NO_LIVENESS_FACE_MARKER) + "\"}")
                                .when().post("/searchFace")
                                .then()
                                .statusCode(422)
                                .body("detail", containsString("Prova de vida não pôde ser avaliada"));
        }

        @Test
        void storesAlignedFacePoseAndQualityOfRegisteredFace() throws SQLException {
                var faceId = given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"aligned-person\",\"face\":{\"base64\":\"" + PNG + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(201)
                                .extract().jsonPath().getLong("faceId");

                try (var connection = dataSource.getConnection();
                                var statement = connection.prepareStatement(
                                                "SELECT aligned_image, pose_yaw, pose_pitch, pose_roll, sharpness, brightness,"
                                                                + " liveness_score, image_width, image_height,"
                                                                + " box_x, box_y, box_width, box_height"
                                                                + " FROM faces WHERE id = ?")) {
                        statement.setLong(1, faceId);
                        try (var row = statement.executeQuery()) {
                                org.junit.jupiter.api.Assertions.assertTrue(row.next());
                                org.junit.jupiter.api.Assertions.assertArrayEquals(
                                                FakeFaceServiceResource.ALIGNED_PNG, row.getBytes("aligned_image"));
                                org.junit.jupiter.api.Assertions.assertEquals(4.5f, row.getFloat("pose_yaw"));
                                org.junit.jupiter.api.Assertions.assertEquals(-3.0f, row.getFloat("pose_pitch"));
                                org.junit.jupiter.api.Assertions.assertEquals(1.5f, row.getFloat("pose_roll"));
                                org.junit.jupiter.api.Assertions.assertEquals(350f, row.getFloat("sharpness"));
                                org.junit.jupiter.api.Assertions.assertEquals(120f, row.getFloat("brightness"));
                                org.junit.jupiter.api.Assertions.assertEquals(0.93f, row.getFloat("liveness_score"));
                                org.junit.jupiter.api.Assertions.assertEquals(640, row.getInt("image_width"));
                                org.junit.jupiter.api.Assertions.assertEquals(800, row.getInt("image_height"));
                                org.junit.jupiter.api.Assertions.assertEquals(10, row.getInt("box_x"));
                                org.junit.jupiter.api.Assertions.assertEquals(20, row.getInt("box_y"));
                                org.junit.jupiter.api.Assertions.assertEquals(300, row.getInt("box_width"));
                                org.junit.jupiter.api.Assertions.assertEquals(400, row.getInt("box_height"));
                        }
                }
        }

        @Test
        void rejectsFaceOutOfPoseOrQualityWithActionableMessage() {
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"identifier\":\"profile-person\",\"face\":{\"base64\":\""
                                                + pngWith(FakeFaceServiceResource.PROFILE_MARKER) + "\"}}")
                                .when().post("/register")
                                .then()
                                .statusCode(422)
                                .body("detail", containsString("rosto virado para o lado (45°; máximo 30°)"))
                                .body("detail", containsString("olhe de frente"));

                // Vários problemas na mesma imagem saem juntos, e a qualidade vale também para a busca.
                given()
                                .contentType(ContentType.JSON)
                                .body("{\"base64\":\"" + pngWith(FakeFaceServiceResource.BLURRY_DARK_MARKER) + "\"}")
                                .when().post("/searchFace")
                                .then()
                                .statusCode(422)
                                .body("detail", containsString("Qualidade facial insuficiente"))
                                .body("detail", containsString("imagem desfocada (nitidez 12; mínimo 40)"))
                                .body("detail", containsString("imagem escura (brilho 20; mínimo 40)"));
        }
}
