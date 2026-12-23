package pbl6.ctsv.mghp.service.authz;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.mghp.dto.authz.Lifecycle;
import pbl6.ctsv.mghp.repository.authz.MghpLifecycleRepository;

@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class MghpContextualRoleContributor implements SubsystemContextualRoleContributor {

    private record Cached(Lifecycle value, Instant at) {
    }

    private final Supplier<Lifecycle> load;

    private final Clock clock;

    private Cached cached;

    @Autowired
    public MghpContextualRoleContributor(MghpLifecycleRepository repository, Clock clock) {
        this(repository::read, clock);
    }

    public MghpContextualRoleContributor(Supplier<Lifecycle> load, Clock clock) {
        this.load = load;
        this.clock = clock;
    }

    @Override
    public SubsystemCode subsystem() {
        return SubsystemCode.MGHP;
    }

    @Override
    public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
        if (identity == null || identity.studentId() == null)
            return List.of();
        var state = current();
        if (!state.active() && !state.historical())
            return List.of();
        return List.of(new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN,
                state.active() ? AccessMode.ACTIVE : AccessMode.HISTORY_ONLY));
    }

    private synchronized Lifecycle current() {
        var now = clock.instant();
        if (cached == null || !now.isBefore(cached.at().plusSeconds(30)))
            cached = new Cached(load.get(), now);
        return cached.value();
    }

    public void invalidateAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate();
                }
            });
        else
            invalidate();
    }

    private synchronized void invalidate() {
        cached = null;
    }

}
