package pbl6.ctsv.mghp.service.signing;

import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningAccess {

    public final FoundationAccess access;

    public final MghpActors actors;

    public final MghpAuthorization permissions;

    public final SigningRepository signingRepository;

    public final AuthAccess auth;

    public SigningAccess(FoundationAccess access, MghpActors actors, MghpAuthorization permissions,
            SigningRepository signingRepository, AuthAccess auth) {
        this.access = access;
        this.actors = actors;
        this.permissions = permissions;
        this.signingRepository = signingRepository;
        this.auth = auth;
    }

    public FoundationAccess.Identity actor(AuthAccess.Principal p) {
        return actors.management(p);
    }

    /**
     * Only worker dispatch after SQL has durably recorded the actor's explicit consent.
     */
    public FoundationAccess.Identity acceptedActor(AuthAccess.Principal p) {
        auth.requireAcceptedWorkAccess(p, p.accountId());
        return access.identify(p, false);
    }

    public static String stepPermission(String stepRole) {
        return switch (stepRole) {
            case "chuyen_vien" -> "mghp.signing.minutes.sign";
            case "pho_phong" -> "mghp.signing.decision.sign";
            case "pho_hieu_truong" -> "mghp.signing.final.sign";
            default -> throw new IllegalArgumentException("Unknown signing step");
        };
    }

    public boolean canSignStep(long user, String stepRole) {
        return permissions.canManagement(user, "mghp.signing.sign")
                && permissions.canManagement(user, stepPermission(stepRole));
    }

    public void require(long user, String stepRole) {
        permissions.requireManagement(user, "mghp.signing.sign");
        permissions.requireManagement(user, stepPermission(stepRole));
    }

    public FoundationAccess.Identity specialist(AuthAccess.Principal p) {
        var i = actor(p);
        permissions.requireManagement(i.userId(), "mghp.signing.prepare");
        return i;
    }

    public boolean readable(long user, long documentVersion) {
        if (!permissions.canManagement(user, "mghp.signing.read"))
            return false;
        if (!signingRepository.mghpVersion(documentVersion))
            return false;
        if (permissions.canManagement(user, "mghp.signing.all.read"))
            return true;
        var request = signingRepository.request(documentVersion);
        if (request != null
                && signingRepository.steps(request.id).stream().anyMatch(s -> Objects.equals(s.userId, user)))
            return true;
        var link = signingRepository.link(documentVersion);
        if (link.minutesId == null || request == null || !"completed".equals(request.state))
            return false;
        return signingRepository.ppReadsMinutes(user, link.minutesId);
    }

    public void requireRead(long user, long version) {
        if (!readable(user, version))
            throw IntakeProblem.missing();
    }

}
