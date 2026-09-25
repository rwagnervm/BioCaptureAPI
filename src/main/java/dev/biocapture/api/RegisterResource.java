package dev.biocapture.api;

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
public class RegisterResource {
    private final RegisterService service;
    private final FacePreparationService faces;

    public RegisterResource(RegisterService service, FacePreparationService faces) {
        this.service = service;
        this.faces = faces;
    }

    @POST
    public Response register(@Valid RegisterRequest request) {
        var result = service.register(request, faces.prepare(request.face()));
        var body = new RegisterResponse(result.identifier(), result.positions(), result.faceId(), result.created());
        return Response.status(result.created() ? Response.Status.CREATED : Response.Status.OK)
                .entity(body)
                .build();
    }
}