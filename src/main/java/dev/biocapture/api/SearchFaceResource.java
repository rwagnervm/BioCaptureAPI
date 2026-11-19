package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import dev.biocapture.api.dto.SearchFaceRequest;
import dev.biocapture.api.dto.SearchFaceResponse;
import dev.biocapture.application.SearchFaceService;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.face.FacePreparationService;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

@Path("/searchFace")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Face")
@SecurityRequirement(name = "ApiKey")
public class SearchFaceResource {
    private final SearchFaceService service;
    private final FacePreparationService preparation;
    private final UploadReader uploads;
    private final FaceConfig config;

    public SearchFaceResource(
            SearchFaceService service,
            FacePreparationService preparation,
            UploadReader uploads,
            FaceConfig config) {
        this.service = service;
        this.preparation = preparation;
        this.uploads = uploads;
        this.config = config;
    }

    @Operation(
            summary = "Identify a person by face (1:N)",
            description = "Compares the face in the probe photo with every enrolled face and returns the closest one. Send the photo as base64 in a JSON body (`base64`) or as the `face` file of a multipart/form-data request. "
                    + "The photo is checked for liveness and quality before the search and is not stored. "
                    + "`score` is the cosine similarity between face embeddings (0 to 1, higher is more similar). `matched` is true when it reaches the face match threshold (default 0.4); "
                    + "then `identifier`, `name` and `faceId` identify the person. When no face reaches the threshold, `matched` is false and `score` still carries the best score found.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Search result (`matched` may be false).", content = @Content(mediaType = "application/json", schema = @Schema(implementation = SearchFaceResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "Photo refused: no detectable face, failed the liveness check (photo of a screen or print) or failed the quality check (head pose, face size, sharpness, brightness). The message says what to fix.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Face service or liveness check unavailable.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public SearchFaceResponse searchJson(@Valid SearchFaceRequest request) {
        return service.search(preparation.decode(request.base64()));
    }

    @Operation(
            summary = "Identify a person by face (1:N)",
            description = "Same as the JSON variant, but the photo is uploaded as the `face` file part of a multipart/form-data request.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Search result (`matched` may be false).", content = @Content(mediaType = "application/json", schema = @Schema(implementation = SearchFaceResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "Photo refused: no detectable face, failed the liveness check (photo of a screen or print) or failed the quality check (head pose, face size, sharpness, brightness). The message says what to fix.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Face service or liveness check unavailable.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public SearchFaceResponse searchMultipart(@RestForm FileUpload face) {
        return service.search(uploads.read(face, "face", config.maxImageBytes()));
    }
}