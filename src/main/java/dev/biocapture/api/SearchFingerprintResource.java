package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import dev.biocapture.api.dto.SearchJsonRequest;
import dev.biocapture.api.dto.SearchResponse;
import dev.biocapture.application.SearchService;
import dev.biocapture.biometrics.FingerprintProcessor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

@Path("/searchFingerprint")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Fingerprint")
@SecurityRequirement(name = "ApiKey")
public class SearchFingerprintResource {
    static final int MAX_LIMIT = 1000;

    private final SearchService service;
    private final FingerprintProcessor processor;
    private final UploadReader uploads;

    public SearchFingerprintResource(SearchService service, FingerprintProcessor processor, UploadReader uploads) {
        this.service = service;
        this.processor = processor;
        this.uploads = uploads;
    }

    @Operation(
            summary = "Identify a person by fingerprint (1:N)",
            description = "Searches all enrolled fingerprints for matches to the probe, sent as base64 in a JSON body (`base64`) or as the `fingerprint` file of a multipart/form-data request. The probe can be a WSQ file or an image of a finger. "
                    + "Returns the matches whose score reaches the fingerprint match threshold (default 40), best first. The score is a SourceAFIS similarity: higher is more similar and it is not limited to 1. "
                    + "Each match carries the person `identifier`, `name`, finger `position` (0 to 9) and `score`. `limit` caps the number of matches returned.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Matches, best first (empty list when nothing reaches the threshold).", content = @Content(mediaType = "application/json", schema = @Schema(implementation = SearchResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "The fingerprint image could not be processed (no usable minutiae).", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public SearchResponse searchJson(
            @Valid SearchJsonRequest request,
            @Parameter(description = "Maximum number of matches to return (default: all matches above the threshold)") @QueryParam("limit") @Min(1) @Max(MAX_LIMIT) Integer limit) {
        return service.search(processor.decodeBase64(request.base64()), limit);
    }

    @Operation(
            summary = "Identify a person by fingerprint (1:N)",
            description = "Same as the JSON variant, but the probe is uploaded as the `fingerprint` file part of a multipart/form-data request.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Matches, best first (empty list when nothing reaches the threshold).", content = @Content(mediaType = "application/json", schema = @Schema(implementation = SearchResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "The fingerprint image could not be processed (no usable minutiae).", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public SearchResponse searchMultipart(
            @RestForm FileUpload fingerprint,
            @Parameter(description = "Maximum number of matches to return (default: all matches above the threshold)") @QueryParam("limit") @Min(1) @Max(MAX_LIMIT) Integer limit) {
        return service.search(uploads.read(fingerprint, "fingerprint"), limit);
    }
}
