package pbl6.ctsv.drl.authz;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.CA_NHAN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.DON_VI;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.LOP;

class DrlAccessPolicyTest {
    @Test
    void onlyTheBallotOwnerIsVisibleInPersonalScope() {
        var ballot = new Assignment(RoundStatus.OPEN, 21L, 22L, 31L, 32L);

        var owner = DrlAccessPolicy.resolve(new UserIdentity(11, 21L, null), CA_NHAN, ballot);
        assertThat(owner.roles()).containsExactly(SINH_VIEN);
        assertThat(owner.visible()).isTrue();
        assertThat(owner.permitsMutation()).isTrue();

        var assignedButNotOwner = DrlAccessPolicy.resolve(new UserIdentity(12, 22L, 31L), CA_NHAN, ballot);
        assertThat(assignedButNotOwner.visible()).isFalse();
        assertThat(assignedButNotOwner.permitsMutation()).isFalse();
    }

    @Test
    void classScopeKeepsBothAssignedRolesAndRejectsAnotherClass() {
        var caller = new UserIdentity(12, 22L, 31L);
        var assignedClass = new Assignment(RoundStatus.OPEN, 21L, 22L, 31L, 32L);
        var otherClass = new Assignment(RoundStatus.OPEN, 22L, 23L, 33L, 32L);

        assertThat(DrlAccessPolicy.resolve(caller, LOP, assignedClass).roles())
                .containsExactlyInAnyOrder(LOP_TRUONG, GVCN);
        assertThat(DrlAccessPolicy.resolve(caller, LOP, otherClass).roles()).isEmpty();
    }

    @Test
    void signingClassAssignmentDoesNotInferThePersonalOwnerFromTheClassLeader() {
        var caller = new UserIdentity(12, 22L, 31L);
        var signingAssignment = new Assignment(RoundStatus.OPEN, null, 22L, 31L, 32L);

        assertThat(DrlAccessPolicy.resolve(caller, CA_NHAN, signingAssignment).roles()).isEmpty();
        assertThat(DrlAccessPolicy.resolve(caller, LOP, signingAssignment).roles())
                .containsExactlyInAnyOrder(LOP_TRUONG, GVCN);
    }

    @Test
    void facultyScopeRequiresTheRepresentativeOfThatFacultyRound() {
        var representative = new UserIdentity(12, null, 32L);
        var assignedFaculty = new Assignment(RoundStatus.OPEN, 21L, 22L, 31L, 32L);
        var otherFaculty = new Assignment(RoundStatus.OPEN, 21L, 22L, 32L, 33L);

        assertThat(DrlAccessPolicy.resolve(representative, DON_VI, assignedFaculty).roles()).containsExactly(KHOA);
        assertThat(DrlAccessPolicy.resolve(representative, DON_VI, otherFaculty).visible()).isFalse();
    }

    @Test
    void anUnassignedRoleNeverMatchesAnAbsentIdentity() {
        var identity = new UserIdentity(12, null, null);
        var vacant = new Assignment(RoundStatus.OPEN, null, null, null, null);

        assertThat(DrlAccessPolicy.resolve(identity, CA_NHAN, vacant).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, LOP, vacant).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, DON_VI, vacant).visible()).isFalse();
    }

    @Test
    void draftRoundRemainsHiddenEvenWithMatchingAssignments() {
        var identity = new UserIdentity(12, 21L, 32L);
        var draft = new Assignment(RoundStatus.DRAFT, 21L, 21L, 32L, 32L);

        assertThat(DrlAccessPolicy.resolve(identity, CA_NHAN, draft).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, LOP, draft).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, DON_VI, draft).visible()).isFalse();
    }

    @Test
    void publishedClassIsVisibleButDoesNotPermitMutation() {
        var leader = new UserIdentity(12, 22L, null);
        var published = new Assignment(RoundStatus.PUBLISHED, 21L, 22L, 31L, 32L);

        var history = DrlAccessPolicy.resolve(leader, LOP, published);
        assertThat(history.roles()).containsExactly(LOP_TRUONG);
        assertThat(history.visible()).isTrue();
        assertThat(history.permitsMutation()).isFalse();
    }

    @Test
    void rejectsNullInputs() {
        var identity = new UserIdentity(12, 21L, 32L);
        var assignment = new Assignment(RoundStatus.OPEN, 21L, 22L, 31L, 32L);

        assertThatThrownBy(() -> DrlAccessPolicy.resolve(null, CA_NHAN, assignment))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DrlAccessPolicy.resolve(identity, null, assignment))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DrlAccessPolicy.resolve(identity, CA_NHAN, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Assignment(null, 21L, 22L, 31L, 32L))
                .isInstanceOf(NullPointerException.class);
    }
}
