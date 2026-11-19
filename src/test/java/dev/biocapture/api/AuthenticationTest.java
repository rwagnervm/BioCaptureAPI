package dev.biocapture.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

@QuarkusTest
@TestProfile(AuthEnabledProfile.class)
class AuthenticationTest {
    @Test
    void rejectsAnonymousRequestsWhenAuthenticationIsEnabled() {
        given()
                .contentType(ContentType.JSON)
                .body("{}")
                .when().post("/searchFingerprint")
                .then()
                .statusCode(401)
                .body("status", equalTo(401));
    }

    @Test
    @TestSecurity(user = "functional-test")
    void acceptsAuthenticatedIdentityWhenAuthenticationIsEnabled() {
        given()
                .contentType(ContentType.JSON)
                .body("{}")
                .when().post("/searchFingerprint")
                .then()
                .statusCode(400);
    }

    @Test
    void acceptsConfiguredApiKey() {
        given()
                .contentType(ContentType.JSON)
                .header("X-API-Key", AuthEnabledProfile.API_KEY)
                .body("{}")
                .when().post("/searchFingerprint")
                .then()
                .statusCode(400);
    }

    @Test
    void rejectsUnknownApiKey() {
        given()
                .contentType(ContentType.JSON)
                .header("X-API-Key", AuthEnabledProfile.API_KEY + "x")
                .body("{}")
                .when().post("/convertFingerprint")
                .then()
                .statusCode(401)
                .contentType("application/problem+json")
                .body("instance", equalTo("/convertFingerprint"));
    }

    @Test
    void protectsEveryBiometricEndpoint() {
        for (var path : new String[] { "/compareFingerprint", "/compareFace", "/register", "/searchFace" }) {
            given()
                    .contentType(ContentType.JSON)
                    .body("{}")
                    .when().post(path)
                    .then()
                    .statusCode(401);
        }
    }
}