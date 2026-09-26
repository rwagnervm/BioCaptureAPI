package dev.biocapture.application;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import dev.biocapture.api.dto.RegisterRequest;
import dev.biocapture.biometrics.FingerprintProcessor;
import dev.biocapture.cache.CachedFingerprint;
import dev.biocapture.cache.FingerprintsCommitted;
import dev.biocapture.error.ApiException;
import dev.biocapture.face.PreparedFace;
import dev.biocapture.persistence.FaceRepository;
import dev.biocapture.persistence.Fingerprint;
import dev.biocapture.persistence.FingerprintRepository;
import dev.biocapture.persistence.Person;
import dev.biocapture.persistence.PersonRepository;
import dev.biocapture.config.FaceConfig;
import dev.biocapture.persistence.FaceSearchCandidate;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class RegisterService {
    private final PersonRepository people;
    private final FingerprintRepository fingerprints;
    private final FingerprintProcessor processor;
    private final Event<FingerprintsCommitted> committedFingerprints;
    private final FaceRepository faces;
    private final FaceConfig faceConfig;

    public RegisterService(
            PersonRepository people,
            FingerprintRepository fingerprints,
            FingerprintProcessor processor,
            Event<FingerprintsCommitted> committedFingerprints,
            FaceRepository faces,
            FaceConfig faceConfig) {
        this.people = people;
        this.fingerprints = fingerprints;
        this.processor = processor;
        this.committedFingerprints = committedFingerprints;
        this.faces = faces;
        this.faceConfig = faceConfig;
    }

    @Transactional
    public RegisterResult register(RegisterRequest request, PreparedFace preparedFace) {
        var inputs = request.fingerprints() == null
                ? List.<dev.biocapture.api.dto.FingerprintInput>of()
                : request.fingerprints();
        if (inputs.isEmpty() && preparedFace == null) {
            throw new ApiException(Response.Status.BAD_REQUEST, "Informe ao menos uma fingerprint ou face");
        }
        validatePositions(request);
        var identifier = request.identifier().trim();
        if (preparedFace != null) {
            validateUniqueFace(identifier, preparedFace);
        }
        var suppliedName = normalizeName(request.name());
        var existing = people.findByIdentifier(identifier);
        var created = existing.isEmpty();
        var person = existing.orElseGet(Person::new);

        if (created) {
            person.identifier = identifier;
            person.name = suppliedName;
            people.persist(person);
            people.flush();
        } else if (suppliedName != null) {
            person.name = suppliedName;
            person.updatedAt = OffsetDateTime.now();
        }

        var positions = new ArrayList<Integer>(inputs.size());
        var changed = new ArrayList<CachedFingerprint>(inputs.size());
        for (var input : inputs) {
            var processed = processor.process(processor.decodeBase64(input.base64()));
            var fingerprint = fingerprints.findByPersonAndPosition(person, input.position().shortValue())
                    .orElseGet(Fingerprint::new);
            fingerprint.person = person;
            fingerprint.positionId = input.position().shortValue();
            fingerprint.imageBytes = processed.imageBytes();
            fingerprint.imageFormat = processed.imageFormat().databaseValue();
            fingerprint.templateBytes = processed.serializedTemplate();
            fingerprint.updatedAt = OffsetDateTime.now();
            fingerprints.persist(fingerprint);
            positions.add(input.position());
            changed.add(new CachedFingerprint(
                    person.id,
                    person.identifier,
                    person.name,
                    input.position(),
                    processed.template()));
        }
        fingerprints.flush();
        Long faceId = preparedFace == null ? null : faces.insert(person.id, preparedFace);
        committedFingerprints.fire(new FingerprintsCommitted(
                person.id,
                person.identifier,
                person.name,
                List.copyOf(changed)));
        return new RegisterResult(
                person.id,
                person.identifier,
                person.name,
                List.copyOf(positions),
                List.copyOf(changed),
                faceId,
                created);
    }

    private void validatePositions(RegisterRequest request) {
        var positions = new HashSet<Integer>();
        if (request.fingerprints() == null) {
            return;
        }
        for (var fingerprint : request.fingerprints()) {
            if (!positions.add(fingerprint.position())) {
                throw new ApiException(Response.Status.BAD_REQUEST, "Posições de fingerprints não podem se repetir");
            }
        }
    }

    private String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return name.trim();
    }

    private void validateUniqueFace(String identifier, PreparedFace preparedFace) {
        var existingByHash = faces.findBySha256(preparedFace.imageSha256());
        if (existingByHash.isPresent()) {
            var existing = existingByHash.get();
            throw new ApiException(
                    Response.Status.CONFLICT,
                    "Face idêntica já cadastrada para o identificador: " + existing.identifier());
        }

        var probe = preparedFace.embedding().values();
        var nearestCandidate = faces.nearest(probe);
        if (nearestCandidate.isPresent()) {
            var candidate = nearestCandidate.get();
            var score = cosine(probe, candidate.embedding());
            if (score >= 0.95) {
                throw new ApiException(
                        Response.Status.CONFLICT,
                        "Face idêntica já cadastrada para o identificador: " + candidate.identifier());
            }
            if (!candidate.identifier().equals(identifier) && score >= faceConfig.matchThreshold()) {
                throw new ApiException(
                        Response.Status.CONFLICT,
                        "Face já cadastrada para outro identificador: " + candidate.identifier());
            }
        }
    }

    private double cosine(float[] left, float[] right) {
        if (left.length != right.length) {
            return 0.0;
        }
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int index = 0; index < left.length; index++) {
            dot += (double) left[index] * right[index];
            leftNorm += (double) left[index] * left[index];
            rightNorm += (double) right[index] * right[index];
        }
        var denominator = Math.sqrt(leftNorm) * Math.sqrt(rightNorm);
        return denominator == 0 ? 0 : dot / denominator;
    }
}