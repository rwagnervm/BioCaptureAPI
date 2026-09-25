package dev.biocapture.api;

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

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public SearchFaceResponse searchJson(@Valid SearchFaceRequest request) {
        return service.search(preparation.decode(request.base64()));
    }

    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public SearchFaceResponse searchMultipart(@RestForm FileUpload face) {
        return service.search(uploads.read(face, "face", config.maxImageBytes()));
    }
}