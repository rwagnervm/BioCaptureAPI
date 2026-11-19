package dev.biocapture.api;

import org.eclipse.microprofile.openapi.annotations.OpenAPIDefinition;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeIn;
import org.eclipse.microprofile.openapi.annotations.info.Info;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeType;
import org.eclipse.microprofile.openapi.annotations.security.SecurityScheme;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;

/** Global OpenAPI documentation: tag descriptions and the API key security scheme. */
@ApplicationPath("/")
@OpenAPIDefinition(info = @Info(title = "BioCaptureAPI", version = "1.0.0"), tags = {
        @Tag(name = "Enrollment", description = "Enroll people with a face and/or fingerprints."),
        @Tag(name = "Face", description = "Face comparison (1:1) and identification (1:N). Photos are checked for liveness "
                + "(rejects photos of screens or prints) and quality (head pose, face size, sharpness, brightness). "
                + "Similarity is the cosine between embeddings, from 0 to 1."),
        @Tag(name = "Fingerprint", description = "Fingerprint comparison (1:1) and identification (1:N) with SourceAFIS. "
                + "Accepts WSQ files or images of a finger. Similarity is a SourceAFIS score: higher is more similar and not limited to 1."),
        @Tag(name = "Utilities", description = "Helper operations, such as converting fingerprint images to WSQ.")
})
@SecurityScheme(
        securitySchemeName = "ApiKey",
        type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.HEADER,
        apiKeyName = "X-API-Key",
        description = "API key sent in the X-API-Key header. Required when authentication is enabled.")
public class OpenApiConfig extends Application {
}
