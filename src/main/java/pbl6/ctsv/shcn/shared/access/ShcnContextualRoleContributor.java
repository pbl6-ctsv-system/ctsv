package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;

/** Supplies verified duties only. Foundation owns ceilings, templates and history read-only projection. */
public final class ShcnContextualRoleContributor implements SubsystemContextualRoleContributor {
    private final org.springframework.transaction.support.TransactionTemplate tx;
    private final ShcnParticipantPresence participants;
    private final ShcnFacultyHeadSource heads;
    private final ShcnSecretarySource secretaries;

    public ShcnContextualRoleContributor(ShcnParticipantPresence participants, ShcnFacultyHeadSource heads,
            org.springframework.transaction.PlatformTransactionManager manager) {
        this(participants, heads, manager, ShcnSecretarySource.none());
    }

    public ShcnContextualRoleContributor(ShcnParticipantPresence participants, ShcnFacultyHeadSource heads,
            org.springframework.transaction.PlatformTransactionManager manager,
            ShcnSecretarySource secretaries) {
        this.secretaries = secretaries;
        this.tx = new org.springframework.transaction.support.TransactionTemplate(manager);
        tx.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setReadOnly(true);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.participants = participants;
        this.heads = heads;
    }

    @Override
    public SubsystemCode subsystem() {
        return SubsystemCode.SHCN;
    }

    @Override
    public List<DynamicRolePresence> findDynamicRoles(UserIdentity who) {
        if (who == null || (who.studentId() == null && who.staffId() == null))
            return List.of();
        return tx.execute(status -> {
            var duties = heads.resolve(who.userId());
            var facts = participants.resolve(who);
            var result = new ArrayList<DynamicRolePresence>();
            if (facts.student())
                result.add(new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN,
                        AccessMode.ACTIVE));
            if (facts.president())
                result.add(new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG,
                        AccessMode.ACTIVE));
            if (facts.teacher())
                result.add(new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN,
                        facts.historyOnly() ? AccessMode.HISTORY_ONLY : AccessMode.ACTIVE));
            if (!duties.isEmpty() || !secretaries.resolve(who.userId()).isEmpty())
                result.add(
                        new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.ACTIVE));
            return List.copyOf(result);
        });
    }
}
