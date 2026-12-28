package pbl6.ctsv.mghp.service.authz;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.dto.authz.OwnershipRequest;
import pbl6.ctsv.mghp.dto.authz.ResourceAccess;
import pbl6.ctsv.mghp.repository.authz.MghpOwnershipRepository;
import pbl6.ctsv.mghp.service.intake.MghpFiles;

@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class MghpPersonalResourceChecks {

    private final MghpOwnershipRepository mghpOwnershipRepository;

    private final MghpFiles files;

    public MghpPersonalResourceChecks(MghpOwnershipRepository mghpOwnershipRepository, @org.springframework.lang.Nullable MghpFiles files) {
        this.mghpOwnershipRepository = mghpOwnershipRepository;
        this.files = files;
    }

    public ResourceAccess requireOwnership(OwnershipRequest request, UserIdentity actor) {
        long student = actor.studentId();
        String key = request.handlerKey();
        if (files == null && key.startsWith("MghpFileController.")) {
            throw new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
        }
        return switch (key) {
            case "ApplicationController.detail", "ApplicationController.resubmit", "ApplicationController.withdraw" ->
                mghpOwnershipRepository.application(id(request, "idHoSo"), student);
            case "ApplicationController.declaration" ->
                mghpOwnershipRepository.submission(id(request, "idHoSo"), id(request, "idPhienBan"), student);
            case "ApplicationController.supplement", "ApplicationController.responseContext",
                    "ApplicationController.respondSupplement" ->
                mghpOwnershipRepository.supplement(id(request, "idYeuCauBoSung"), student);
            case "ApplicationController.form" -> mghpOwnershipRepository.round(positive(request.roundParameter()));
            case "ApplicationController.markRead" ->
                mghpOwnershipRepository.notification(id(request, "idThongBao"), actor.userId());
            case "MghpController.round" -> mghpOwnershipRepository.round(id(request, "idDotXet"));
            case "BenefitController.read" -> mghpOwnershipRepository.benefit(id(request, "id"), student);
            case "EvidenceLifecycleController.context" ->
                mghpOwnershipRepository.context(id(request, "context"), student);
            case "EvidenceLifecycleController.duty" -> mghpOwnershipRepository.duty(id(request, "duty"), student);
            case "EvidenceLifecycleController.request", "EvidenceLifecycleController.respond" ->
                mghpOwnershipRepository.evidenceRequest(id(request, "request"), student);
            case "ReviewContinuationController.history" ->
                mghpOwnershipRepository.application(id(request, "root"), student);
            case "MghpFileController.download" -> {
                files.requireOwned(id(request, "idTep"), actor);
                yield new ResourceAccess(false);
            }
            case "MghpFileController.operation" -> {
                String op = request.path("operation");
                try {
                    if (op == null || !op.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
                        throw invalid();
                    files.requireOperation(UUID.fromString(op), actor.userId());
                }
                catch (IllegalArgumentException e) {
                    throw invalid();
                }
                yield new ResourceAccess(false);
            }
            // Collection SQL must still intersect studentId; these operations have no
            // object in the path.
            case "ApplicationController.list", "ApplicationController.inbox", "ApplicationController.initial",
                    "MghpController.rounds", "BenefitController.mine", "EvidenceLifecycleController.own",
                    "PortalController.profile", "PortalController.results", "RoundFilterController.read",
                    "MghpFileController.evidence" ->
                new ResourceAccess(false);
            default -> throw new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
        };
    }

    private long id(OwnershipRequest request, String name) {
        return positive(request.path(name));
    }

    private long positive(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}"))
            throw invalid();
        try {
            return Long.parseLong(value);
        }
        catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private AuthorizationFailure invalid() {
        return new AuthorizationFailure(400, "VALIDATION_ERROR", "NONE");
    }

}
