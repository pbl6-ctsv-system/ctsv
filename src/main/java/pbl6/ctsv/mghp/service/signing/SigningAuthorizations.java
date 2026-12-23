package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.decision.DecisionReads;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningAuthorizations {

    public final SigningRepository signingRepository;

    public final SigningAccess access;

    public final IntakeConfiguration config;

    public final DecisionReads hashing;

    public SigningAuthorizations(SigningRepository signingRepository, SigningAccess access, IntakeConfiguration config,
            DecisionReads hashing) {
        this.signingRepository = signingRepository;
        this.access = access;

        this.config = config;
        this.hashing = hashing;
    }

    public ApplicationDetail list(AuthAccess.Principal p, long id) {
        var a = access.specialist(p);
        var step = signingRepository.find(SigningStep.class, id);
        return view(step, a.userId());
    }

    public ApplicationDetail view(SigningStep step, long user) {
        var q = signingRepository.find(SigningRequest.class, step.requestId);
        access.requireRead(user, q.versionId);
        var rows = signingRepository.authorizations(step.id);
        return new ApplicationDetail(map("items", rows), "\""
                + hashing.hash(List.of("P11/authority", Base64.getEncoder().encodeToString(q.fence), rows)) + "\"");
    }

    public ApplicationDetail add(AuthAccess.Principal p, long id, JsonNode body, String tag) {
        var actor = access.specialist(p);
        config.lockWrites();
        var step = signingRepository.find(SigningStep.class, id);
        var q = signingRepository.lock(step.requestId);
        SigningDocuments.tag(tag, view(step, actor.userId()).tag());
        editable(q, step);
        var allowed = Set.of("type", "authorizedSignerEmail", "evidenceFileId", "evidenceReference", "effectiveAt",
                "expiresAt");
        if (body == null || !body.isObject())
            throw IntakeProblem.invalid("body");
        body.fieldNames().forEachRemaining(k -> {
            if (!allowed.contains(k))
                throw IntakeProblem.invalid(k);
        });
        for (String key : List.of("type", "authorizedSignerEmail", "effectiveAt"))
            if (!body.has(key))
                throw IntakeProblem.invalid(key);
        if (!"send_for_selected_signer".equals(text(body.get("type"), "type", 128, true))
                || !step.email.equals(text(body.get("authorizedSignerEmail"), "authorizedSignerEmail", 254, true)))
            throw IntakeProblem.conflict("AUTHORIZATION_CONFLICT");
        String reference = body.hasNonNull("evidenceReference")
                ? text(body.get("evidenceReference"), "evidenceReference", 512, true) : null;
        Long file = body.hasNonNull("evidenceFileId") ? id(body.get("evidenceFileId"), "evidenceFileId") : null;
        if (reference == null && file == null)
            throw IntakeProblem.invalid("evidenceReference");
        Instant effective = instant(body, "effectiveAt", false), expires = instant(body, "expiresAt", true);
        if (expires != null && !expires.isAfter(effective))
            throw IntakeProblem.invalid("expiresAt");
        long added = signingRepository.addAuthorization(step, actor.userId(), reference, file, effective, expires);
        signingRepository.audit(actor.userId(), "SIGNING_AUTHORITY_ADD", q.versionId, reference);
        signingRepository.touch(q);
        var result = signingRepository.authorization(added);
        return new ApplicationDetail(result, view(step, actor.userId()).tag());
    }

    public Instant instant(JsonNode b, String key, boolean nullable) {
        if (!b.hasNonNull(key) && nullable)
            return null;
        try {
            return OffsetDateTime.parse(text(b.get(key), key, 64, true)).toInstant();
        }
        catch (DateTimeException e) {
            throw IntakeProblem.invalid(key);
        }
    }

    public void editable(SigningRequest q, SigningStep step) {
        if (!Set.of("prepared", "waiting_next").contains(q.state) || !"waiting".equals(step.state)
                || !"current".equals(signingRepository.link(q.versionId).state))
            throw IntakeProblem.conflict("AUTHORIZATION_CONFLICT");
    }

    public ApplicationDetail revoke(AuthAccess.Principal p, long id, JsonNode body, String tag) {
        var actor = access.specialist(p);
        shape(body, List.of("reason"));
        String reason = text(body.get("reason"), "reason", 4000, true);
        config.lockWrites();
        var row = signingRepository.authorization(id);
        var step = signingRepository.find(SigningStep.class, Long.parseLong(row.get("stepId").toString()));
        var q = signingRepository.lock(step.requestId);
        SigningDocuments.tag(tag, view(step, actor.userId()).tag());
        editable(q, step);
        signingRepository.revokeAuthorization(id, actor.userId(), reason);
        signingRepository.audit(actor.userId(), "SIGNING_AUTHORITY_REVOKE", q.versionId, reason);
        signingRepository.touch(q);
        return new ApplicationDetail(signingRepository.authorization(id), view(step, actor.userId()).tag());
    }

}
