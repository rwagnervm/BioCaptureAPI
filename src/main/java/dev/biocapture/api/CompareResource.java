package dev.biocapture.api;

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
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

@Path("/compare")
@Produces(MediaType.APPLICATION_JSON)
public class CompareResource {
    private final CompareService service;
    private final FingerprintProcessor processor;
    private final UploadReader uploads;

    public CompareResource(CompareService service, FingerprintProcessor processor, UploadReader uploads) {
        this.service = service;
        this.processor = processor;
        this.uploads = uploads;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public CompareResponse compareJson(@Valid CompareJsonRequest request) {
        return new CompareResponse(service.compare(
                processor.decodeBase64(request.probe()),
                processor.decodeBase64(request.candidate())));
    }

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