package pbl6.ctsv.drl.authz;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.RoundState;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static org.assertj.core.api.Assertions.assertThat;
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
        var ballot = new Assignment(RoundState.OPEN, 21L, 22L, 31L, 32L);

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
        var assignedClass = new Assignment(RoundState.OPEN, 21L, 22L, 31L, 32L);
        var otherClass = new Assignment(RoundState.OPEN, 22L, 23L, 33L, 32L);

        assertThat(DrlAccessPolicy.resolve(caller, LOP, assignedClass).roles())
                .containsExactlyInAnyOrder(LOP_TRUONG, GVCN);
        assertThat(DrlAccessPolicy.resolve(caller, LOP, otherClass).roles()).isEmpty();
    }

    @Test
    void facultyScopeRequiresTheRepresentativeOfThatFacultyRound() {
        var representative = new UserIdentity(12, null, 32L);
        var assignedFaculty = new Assignment(RoundState.OPEN, 21L, 22L, 31L, 32L);
        var otherFaculty = new Assignment(RoundState.OPEN, 21L, 22L, 32L, 33L);

        assertThat(DrlAccessPolicy.resolve(representative, DON_VI, assignedFaculty).roles()).containsExactly(KHOA);
        assertThat(DrlAccessPolicy.resolve(representative, DON_VI, otherFaculty).visible()).isFalse();
    }

    @Test
    void anUnassignedRoleNeverMatchesAnAbsentIdentity() {
        var identity = new UserIdentity(12, null, null);
        var vacant = new Assignment(RoundState.OPEN, null, null, null, null);

        assertThat(DrlAccessPolicy.resolve(identity, CA_NHAN, vacant).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, LOP, vacant).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, DON_VI, vacant).visible()).isFalse();
    }

    @Test
    void initialRoundRemainsHiddenEvenWithMatchingAssignments() {
        var identity = new UserIdentity(12, 21L, 32L);
        var initial = new Assignment(RoundState.INITIAL, 21L, 21L, 32L, 32L);

        assertThat(DrlAccessPolicy.resolve(identity, CA_NHAN, initial).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, LOP, initial).visible()).isFalse();
        assertThat(DrlAccessPolicy.resolve(identity, DON_VI, initial).visible()).isFalse();
    }

    @Test
    void publishedClassIsVisibleButDoesNotPermitMutation() {
        var leader = new UserIdentity(12, 22L, null);
        var published = new Assignment(RoundState.PUBLISHED, 21L, 22L, 31L, 32L);

        var history = DrlAccessPolicy.resolve(leader, LOP, published);
        assertThat(history.roles()).containsExactly(LOP_TRUONG);
        assertThat(history.visible()).isTrue();
        assertThat(history.permitsMutation()).isFalse();
    }
}
