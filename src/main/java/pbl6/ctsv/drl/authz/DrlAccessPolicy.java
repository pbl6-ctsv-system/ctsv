package pbl6.ctsv.drl.authz;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;

/** Checks DRL object scope before the caller resolves effective permissions and the action's business rules. */
public final class DrlAccessPolicy {

    /** Facts loaded from the requested object and its class, faculty and round on the server. */
    public record Assignment(RoundStatus roundStatus, Long ownerStudentId, Long classLeaderStudentId,
                             Long advisorStaffId, Long facultyRepresentativeStaffId) {
        public Assignment {
            Objects.requireNonNull(roundStatus, "roundStatus");
        }
    }

    public static final class ScopeAccess {
        private final Set<DynamicRoleCode> roles;
        private final boolean permitsMutation;

        private ScopeAccess(Set<DynamicRoleCode> roles, RoundStatus roundStatus) {
            this.roles = Set.copyOf(roles);
            this.permitsMutation = !roles.isEmpty() && roundStatus == RoundStatus.OPEN;
        }

        public Set<DynamicRoleCode> roles() {
            return roles;
        }

        public boolean visible() {
            return !roles.isEmpty();
        }

        /** A mutation is in scope. The caller still checks its effective permission and business conditions. */
        public boolean permitsMutation() {
            return permitsMutation;
        }
    }

    private DrlAccessPolicy() {}

    public static ScopeAccess resolve(UserIdentity identity, DynamicScope scope, Assignment assignment) {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(assignment, "assignment");
        var roles = EnumSet.noneOf(DynamicRoleCode.class);
        if (assignment.roundStatus() == RoundStatus.DRAFT) {
            return new ScopeAccess(roles, assignment.roundStatus());
        }

        switch (scope) {
            case CA_NHAN -> addMatchingRole(roles, identity.studentId(), assignment.ownerStudentId(),
                    DynamicRoleCode.SINH_VIEN);
            case LOP -> {
                addMatchingRole(roles, identity.studentId(), assignment.classLeaderStudentId(),
                        DynamicRoleCode.LOP_TRUONG);
                addMatchingRole(roles, identity.staffId(), assignment.advisorStaffId(), DynamicRoleCode.GVCN);
            }
            case DON_VI -> addMatchingRole(roles, identity.staffId(), assignment.facultyRepresentativeStaffId(),
                    DynamicRoleCode.KHOA);
        }
        return new ScopeAccess(roles, assignment.roundStatus());
    }

    private static void addMatchingRole(Set<DynamicRoleCode> roles, Long callerId, Long assignedId,
                                        DynamicRoleCode role) {
        if (callerId != null && callerId.equals(assignedId)) {
            roles.add(role);
        }
    }
}
