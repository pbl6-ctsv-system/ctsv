package pbl6.ctsv.mghp.service.intake;

import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.authz.MghpContextualRoleContributor;
import pbl6.ctsv.shared.files.ManagedFiles;

@Service
@ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
public class MghpFileUseCases {

    private final MghpContextualRoleContributor lifecycle;

    private final MghpActors actors;

    private final FoundationAccess identity;

    private final MghpAuthorization permissions;

    private final ManagedFiles files;

    private final MghpFiles policy;

    private final TransactionTemplate transactions;

    public MghpFileUseCases(FoundationAccess identity, MghpActors actors, MghpAuthorization permissions,
            MghpFiles policy, ManagedFiles files, PlatformTransactionManager manager,
            MghpContextualRoleContributor lifecycle) {

        this.identity = identity;
        this.actors = actors;
        this.permissions = permissions;
        this.policy = policy;
        this.files = files;
        this.lifecycle = lifecycle;
        this.transactions = new TransactionTemplate(manager);
    }

    public void upload(AuthAccess.Principal p, FoundationAccess.Identity actor, boolean evidence,
            FoundationAuthzPort.UserIdentity requestIdentity) {
        transactions.executeWithoutResult(s -> {
            var now = identity.identify(p, true);
            if (now.userId() != actor.userId())
                throw new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
            uploadPermission(actor, evidence, requestIdentity);
        });
    }

    public Map<String, Object> operation(String operation, FoundationAccess.Identity a) {
        return transactions.execute(s -> {
            var op = files.operation(MghpFiles.SCOPE, uuid(operation), a.userId());
            return IntakeMapping.map("requestId", op.requestId(), "state", op.state(), "file",
                    op.file() == null ? null : dto(op.file()));
        });
    }

    public void checkReadAccess(long id, FoundationAccess.Identity a) {
        transactions.executeWithoutResult(s -> {
            if (!policy.canRead(id, a))
                throw missing();
        });
    }

    public void recheckReadAccess(AuthAccess.Principal p, FoundationAccess.Identity a, long id) {
        transactions.executeWithoutResult(s -> {
            var now = identity.identify(p, true);
            if (now.userId() != a.userId() || !policy.canRead(id, a))
                throw missing();
        });
    }

    public void uploadPermission(FoundationAccess.Identity actor, boolean evidence,
            FoundationAuthzPort.UserIdentity requestIdentity) {
        if (evidence) {
            var i = requestIdentity;
            permissions.requirePersonalPermission(i, "ctsv.files.uploadEvidence");
            permissions.requirePersonalPermission(i, "mghp.self.interact");
            if (lifecycle.findDynamicRoles(i)
                .stream()
                .noneMatch(p -> p.mode() == SubsystemContextualRoleContributor.AccessMode.ACTIVE))
                throw new AuthorizationFailure(403, "ROUND_READ_ONLY", "NONE");
        }
        else {
            permissions.requireManagement(actor.userId(), "ctsv.files.uploadDocument");
            if (!permissions.canManagement(actor.userId(), "mghp.config.manage")
                    && !permissions.canManagement(actor.userId(), "mghp.round.manage"))
                permissions.requireManagement(actor.userId(), "mghp.signing.prepare");
        }
    }

    public static UUID uuid(String value) {
        if (value == null
                || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw IntakeProblem.invalid("Idempotency-Key");
        return UUID.fromString(value);
    }

    public static Map<String, Object> dto(ManagedFiles.Info f) {
        return IntakeMapping.map("id", f.id(), "fileName", f.name(), "contentType", "application/pdf", "size",
                Long.toString(f.size()), "sha256", f.sha256(), "state", f.ready() ? "ready" : "pending");
    }

    public static AuthorizationFailure missing() {
        return new AuthorizationFailure(404, "RESOURCE_NOT_FOUND", "NONE");
    }

    public FoundationAccess.Identity authorizeUpload(AuthAccess.Principal principal, boolean evidence,
            FoundationAuthzPort.UserIdentity requestIdentity) {
        var actor = evidence ? actors.personal(principal) : actors.management(principal);
        uploadPermission(actor, evidence, requestIdentity);
        return actor;
    }

    public FoundationAccess.Identity identify(AuthAccess.Principal principal) {
        return actors.actor(principal);
    }

    public ManagedFiles.Pdf readDocument(AuthAccess.Principal principal, FoundationAccess.Identity actor, long id) {
        checkReadAccess(id, actor);
        // The download must stay outside SQL transactions; authorization is checked again
        // before returning bytes.
        var pdf = files.read(id);
        recheckReadAccess(principal, actor, id);
        return pdf;
    }

}
