package pbl6.ctsv.mghp.service.intake;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.repository.intake.MghpFileBindings;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.signing.SigningAccess;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shared.files.ManagedFiles;

@Component
@ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
public class MghpFiles implements FileReadPolicy {

    public static final String SCOPE = IntakeRules.FILE_SCOPE;

    private final ManagedFiles storage;

    private final MghpFileBindings bindings;

    private final MghpAuthorization permissions;

    private final ObjectProvider<SigningAccess> signing;

    public MghpFiles(ManagedFiles storage, MghpFileBindings bindings, MghpAuthorization permissions,
            ObjectProvider<SigningAccess> signing) {
        this.storage = storage;
        this.bindings = bindings;
        this.permissions = permissions;
        this.signing = signing;
    }

    @Override
    public String scope() {
        return SCOPE;
    }

    @Override
    public boolean ownsLegacy(long file) {
        var b = bindings.facts(file, null);
        var s = signing.getIfAvailable();
        return b.bound() || s != null && !s.signingRepository.documentsForFile(file).isEmpty();
    }

    private boolean foreign(ManagedFiles.Scoped f) {
        return f.scope() != null && f.scope().startsWith("module:") && !SCOPE.equals(f.scope());
    }

    @Override
    public Optional<Boolean> legacyDecision(long file, Identity actor) {
        var stored = storage.describeScoped(file);
        if (foreign(stored))
            return Optional.empty();
        var b = bindings.facts(file, actor.studentId());
        var s = signing.getIfAvailable();
        boolean own = b.bound() || b.upload() || s != null && !s.signingRepository.documentsForFile(file).isEmpty();
        return own ? Optional.of(canRead(file, actor)) : Optional.empty();
    }

    @Override
    public boolean canRead(long file, Identity actor) {
        var stored = storage.describeScoped(file);
        if (foreign(stored))
            return false;
        var b = bindings.facts(file, actor.studentId());
        if (b.application() && permissions.canManagement(actor.userId(), "mghp.record.read"))
            return true;
        if (b.template() && (permissions.canManagement(actor.userId(), "mghp.config.read")
                || permissions.canManagement(actor.userId(), "mghp.round.read")))
            return true;
        if (b.publication() && permissions.canManagement(actor.userId(), "mghp.decision.read"))
            return true;
        var s = signing.getIfAvailable();
        if (s != null
                && s.signingRepository.documentsForFile(file).stream().anyMatch(v -> s.readable(actor.userId(), v)))
            return true;
        boolean unbound = !stored.bound() && !b.bound();
        if (unbound && Objects.equals(stored.file().owner(), actor.userId())
                && (SCOPE.equals(stored.scope()) || b.upload())) {
            if (permissions.canManagement(actor.userId(), "ctsv.files.uploadDocument")
                    && (permissions.canManagement(actor.userId(), "mghp.config.manage")
                            || permissions.canManagement(actor.userId(), "mghp.round.manage")
                            || permissions.canManagement(actor.userId(), "mghp.signing.prepare")))
                return true;
        }
        if (actor.studentId() != null && (b.ownApplication() || b.publicTemplate()
                || unbound && Objects.equals(stored.file().owner(), actor.userId())
                        && (SCOPE.equals(stored.scope()) || b.upload()))) {
            try {
                permissions.requirePersonalPermission(new UserIdentity(actor.userId(), actor.studentId(), null),
                        "mghp.self.read");
                return true;
            }
            catch (AuthorizationFailure e) {
                if (e.status() == 403)
                    return false;
                throw e;
            }
        }
        return false;
    }

    /**
     * Ownership stage only: the HTTP interceptor performs dynamic permission afterwards.
     */
    public void requireOwned(long file, UserIdentity actor) {
        ManagedFiles.Scoped stored;
        try {
            stored = storage.describeScoped(file);
        }
        catch (FileProblem error) {
            if (error.status() == 404)
                throw missing();
            throw error;
        }
        if (foreign(stored))
            throw missing();
        var b = bindings.facts(file, actor.studentId());
        if (b.ownApplication() || b.publicTemplate())
            return;
        if (!stored.bound() && !b.bound() && Objects.equals(stored.file().owner(), actor.userId())
                && (SCOPE.equals(stored.scope()) || b.upload()))
            return;
        throw missing();
    }

    public void requireOperation(UUID operation, long owner) {
        try {
            storage.operation(SCOPE, operation, owner);
        }
        catch (FileProblem e) {
            if (e.status() == 404)
                throw missing();
            throw e;
        }
    }

    private AuthorizationFailure missing() {
        return new AuthorizationFailure(404, "RESOURCE_NOT_FOUND", "NONE");
    }

}
