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
}