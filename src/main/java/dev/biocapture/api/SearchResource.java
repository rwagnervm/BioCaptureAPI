package dev.biocapture.api;

import dev.biocapture.api.dto.SearchJsonRequest;
import dev.biocapture.api.dto.SearchResponse;
import dev.biocapture.application.SearchService;
import dev.biocapture.biometrics.FingerprintProcessor;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

@Path("/search")
@Produces(MediaType.APPLICATION_JSON)
public class SearchResource {
    private final SearchService service;
    private final FingerprintProcessor processor;
    private final UploadReader uploads;

    public SearchResource(SearchService service, FingerprintProcessor processor, UploadReader uploads) {
        this.service = service;
        this.processor = processor;
        this.uploads = uploads;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public SearchResponse searchJson(@Valid SearchJsonRequest request) {
        return service.search(processor.decodeBase64(request.base64()));
    }

    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public SearchResponse searchMultipart(@RestForm FileUpload fingerprint) {
        return service.search(uploads.read(fingerprint, "fingerprint"));
    }
}