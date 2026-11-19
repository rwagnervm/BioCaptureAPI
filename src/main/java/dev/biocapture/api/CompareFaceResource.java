package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import dev.biocapture.api.dto.CompareFaceRequest;
import dev.biocapture.api.dto.CompareFaceResponse;
import dev.biocapture.application.CompareFaceService;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.face.FacePreparationService;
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

@Path("/compareFace")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Face")
@SecurityRequirement(name = "ApiKey")
public class CompareFaceResource {
    private final CompareFaceService service;
    private final FacePreparationService preparation;
    private final UploadReader uploads;
    private final FaceConfig config;

    public CompareFaceResource(
            CompareFaceService service,
            FacePreparationService preparation,
            UploadReader uploads,
            FaceConfig config) {
        this.service = service;
        this.preparation = preparation;
        this.uploads = uploads;
        this.config = config;
    }

    @Operation(
            summary = "Compare two face photos (1:1)",
            description = "Compares the faces in the `probe` and `candidate` photos (base64) and returns their cosine similarity (0 to 1, higher is more similar) in `score`. `matched` is true when it reaches the face match threshold (default 0.4). "
                    + "Both photos must pass the liveness and quality checks. Nothing is stored.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Comparison result.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompareFaceResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "Photo refused: no detectable face, failed the liveness check (photo of a screen or print) or failed the quality check (head pose, face size, sharpness, brightness). The message says what to fix.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Face service or liveness check unavailable.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public CompareFaceResponse compareJson(@Valid CompareFaceRequest request) {
        return service.compare(
                preparation.decode(request.probe()),
                preparation.decode(request.candidate()));
    }

    @Operation(
            summary = "Compare two face photos (1:1)",
            description = "Same as the JSON variant, but both photos are uploaded as the `probe` and `candidate` file parts of a multipart/form-data request.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Comparison result.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompareFaceResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "Photo refused: no detectable face, failed the liveness check (photo of a screen or print) or failed the quality check (head pose, face size, sharpness, brightness). The message says what to fix.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Face service or liveness check unavailable.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public CompareFaceResponse compareMultipart(
            @RestForm FileUpload probe,
            @RestForm FileUpload candidate) {
        return service.compare(
                uploads.read(probe, "probe", config.maxImageBytes()),
                uploads.read(candidate, "candidate", config.maxImageBytes()));
    }
}
