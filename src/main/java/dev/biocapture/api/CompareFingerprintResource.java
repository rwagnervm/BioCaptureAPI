package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import dev.biocapture.api.dto.CompareJsonRequest;
import dev.biocapture.api.dto.CompareResponse;
import dev.biocapture.application.CompareService;
import dev.biocapture.biometrics.FingerprintProcessor;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

@Path("/compareFingerprint")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Fingerprint")
@SecurityRequirement(name = "ApiKey")
public class CompareFingerprintResource {
    private final CompareService service;
    private final FingerprintProcessor processor;
    private final UploadReader uploads;

    public CompareFingerprintResource(CompareService service, FingerprintProcessor processor, UploadReader uploads) {
        this.service = service;
        this.processor = processor;
        this.uploads = uploads;
    }

    @Operation(
            summary = "Compare two fingerprints (1:1)",
            description = "Compares the `probe` and `candidate` fingerprints (base64; WSQ or image of a finger) and returns the SourceAFIS similarity in `score`. Higher is more similar and the score is not limited to 1; "
                    + "scores at or above the fingerprint match threshold (default 40) indicate the same finger. Nothing is stored.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Comparison result.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompareResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "The fingerprint image could not be processed (no usable minutiae).", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public CompareResponse compareJson(@Valid CompareJsonRequest request) {
        return new CompareResponse(service.compare(
                processor.decodeBase64(request.probe()),
                processor.decodeBase64(request.candidate())));
    }

    @Operation(
            summary = "Compare two fingerprints (1:1)",
            description = "Same as the JSON variant, but both fingerprints are uploaded as the `probe` and `candidate` file parts of a multipart/form-data request.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Comparison result.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompareResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "The fingerprint image could not be processed (no usable minutiae).", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public CompareResponse compareMultipart(
            @RestForm FileUpload probe,
            @RestForm FileUpload candidate) {
        return new CompareResponse(service.compare(
                uploads.read(probe, "probe"),
                uploads.read(candidate, "candidate")));
    }
}