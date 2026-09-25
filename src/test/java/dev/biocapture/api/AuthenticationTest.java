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
                .when().post("/search")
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
                .when().post("/search")
                .then()
                .statusCode(400);
    }
}