package dev.biocapture.api;

import dev.biocapture.api.dto.ProblemDetails;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import java.util.Base64;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.logging.Logger;

import dev.biocapture.api.dto.ConvertFingerprintRequest;
import dev.biocapture.api.dto.ConvertFingerprintResponse;
import dev.biocapture.application.ConvertedFingerprintService;
import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.biometrics.WsqVersion;
import dev.biocapture.error.ApiException;
import dev.biocapture.face.WsqConversionGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

@Path("/convertFingerprint")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "Utilities")
@SecurityRequirement(name = "ApiKey")
public class ConvertFingerprintResource {
    private static final Logger LOG = Logger.getLogger(ConvertFingerprintResource.class);

    private final WsqConversionGateway gateway;
    private final FingerprintProcessor processor;
    private final ConvertedFingerprintService recorder;

    public ConvertFingerprintResource(
            WsqConversionGateway gateway,
            FingerprintProcessor processor,
            ConvertedFingerprintService recorder) {
        this.gateway = gateway;
        this.processor = processor;
        this.recorder = recorder;
    }

    @Operation(
            summary = "Convert a fingerprint image to WSQ",
            description = "Receives a standard fingerprint image (base64) and returns the generated WSQ (base64). "
                    + "`version` selects the algorithm: v1 (default, adaptive threshold), v2 (Gabor filter, better quality) or v3 (Neurotechnology VeriFinger SDK, when available). "
                    + "Every conversion, successful or not, is kept in the conversion history.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "WSQ image generated.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ConvertFingerprintResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid request: missing or malformed field, invalid base64 or unreadable image.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "401", description = "Missing or invalid API key (`X-API-Key`), when authentication is enabled.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "422", description = "The image could not be converted.", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class))),
            @APIResponse(responseCode = "503", description = "Conversion service unavailable (v3 requires the SDK).", content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetails.class)))
    })
    @POST
    public ConvertFingerprintResponse convert(
            @Valid @NotNull(message = "O corpo da requisição é obrigatório") ConvertFingerprintRequest request,
            @Parameter(description = "Algorithm version: v1 (default), v2 or v3") @QueryParam("version") String versionParam) {
        var version = WsqVersion.parse(versionParam);
        var rawImage = processor.decodeBase64(request.image());

        byte[] wsqBytes;
        try {
            wsqBytes = gateway.encode(rawImage, version);
        } catch (ApiException exception) {
            saveHistory(rawImage, null, version, "ERROR",
                    exception.status().getStatusCode() + " " + exception.getMessage());
            throw exception;
        }
        saveHistory(rawImage, wsqBytes, version, "SUCCESS", null);
        return new ConvertFingerprintResponse(Base64.getEncoder().encodeToString(wsqBytes));
    }

    /**
     * O histórico é auxiliar: uma falha ao gravá-lo nunca deve alterar a resposta
     * da conversão.
     */
    private void saveHistory(byte[] original, byte[] wsq, WsqVersion version, String status, String error) {
        try {
            recorder.record(original, wsq, version.code(), status, error);
        } catch (RuntimeException exception) {
            LOG.error("Falha ao registrar conversão de impressão digital", exception);
        }
    }
}
