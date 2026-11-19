package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import dev.biocapture.api.dto.RegisterRequest;
import dev.biocapture.api.dto.RegisterResponse;
import dev.biocapture.application.RegisterService;
import dev.biocapture.face.FacePreparationService;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/register")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Enrollment")
@SecurityRequirement(name = "ApiKey")
public class RegisterResource {
    private final RegisterService service;
    private final FacePreparationService faces;

    public RegisterResource(RegisterService service, FacePreparationService faces) {
        this.service = service;
        this.faces = faces;
    }

    @Operation(
            summary = "Enroll a person with a face and/or fingerprints",
            description = "Creates the person identified by `identifier` (for example a CPF) or updates it when it already exists. "
                    + "Accepts up to 10 fingerprints (each with its finger `position`, 0 to 9; WSQ or image, base64) and one optional face photo (base64). "
                    + "Fingerprints are converted to templates for 1:N search. The face goes through the liveness and quality checks and is stored with its embedding, normalized crop and quality metrics. "
                    + "Responds 201 when the person is new and 200 when an existing one was updated.")
    @APIResponses({
            @APIResponse(responseCode = "201", description = "Person created.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = RegisterResponse.class))),
            @APIResponse(responseCode = "200", description = "Existing person updated.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = RegisterResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "409", description = "The fingerprint or face already belongs to another identifier.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "Fingerprint unusable or face refused (no face, liveness or quality check failed). The message says what to fix.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Face service or liveness check unavailable.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    public Response register(@Valid RegisterRequest request) {
        var result = service.register(request, faces.prepare(request.face()));
        var body = new RegisterResponse(result.identifier(), result.positions(), result.faceId(), result.created());
        return Response.status(result.created() ? Response.Status.CREATED : Response.Status.OK)
                .entity(body)
                .build();
    }
}