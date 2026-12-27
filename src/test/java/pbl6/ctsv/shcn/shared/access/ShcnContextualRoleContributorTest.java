package pbl6.ctsv.shcn.shared.access;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ShcnContextualRoleContributorTest {
 final ShcnParticipantPresence participants=mock(ShcnParticipantPresence.class);final ShcnFacultyHeadSource heads=mock(ShcnFacultyHeadSource.class);
 final UserIdentity who=new UserIdentity(7,11L,13L);final ShcnContextualRoleContributor contributor=new ShcnContextualRoleContributor(participants,heads,new Tx());
 @Test void unrelatedIdentityReturnsNoRolesWithoutSourceReads(){assertThat(contributor.findDynamicRoles(new UserIdentity(7,null,null))).isEmpty();verifyNoInteractions(heads,participants);}
 @Test void historyTeacherAdvertisesReadOnlyModeWhileOtherDutiesRemainActive(){when(participants.resolve(who)).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return new ShcnParticipantPresence.Presence(true,true,true,true);});when(heads.resolve(7)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));assertThat(contributor.subsystem()).isEqualTo(SubsystemCode.SHCN);var result=contributor.findDynamicRoles(who);assertThat(result).hasSize(4);assertThat(result).filteredOn(r->r.roleCode()==DynamicRoleCode.GVCN).extracting(DynamicRolePresence::mode).containsExactly(AccessMode.HISTORY_ONLY);assertThat(result).filteredOn(r->r.roleCode()!=DynamicRoleCode.GVCN).allMatch(r->r.mode()==AccessMode.ACTIVE);}
 @Test void unavailableSourceDoesNotInventFacultyOrClassDuties(){when(heads.resolve(7)).thenThrow(new ShcnParticipantRolePort.Failure());assertThatThrownBy(()->contributor.findDynamicRoles(who)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(participants);}
 @Test void SK04_secretaryDutyAdvertisesKhoaWithoutHeadOrAssignmentManagement(){
  var source=mock(ShcnSecretarySource.class);when(source.resolve(7)).thenReturn(List.of(new ShcnSecretarySource.Duty(7,13,9,"CNTT")));
  when(participants.resolve(who)).thenReturn(new ShcnParticipantPresence.Presence(false,false,false,false));
  var result=new ShcnContextualRoleContributor(participants,heads,new Tx(),source).findDynamicRoles(who);
  assertThat(result).containsExactly(new DynamicRolePresence(DynamicScope.DON_VI,DynamicRoleCode.KHOA,AccessMode.ACTIVE));
 }
 static class Tx extends AbstractPlatformTransactionManager {protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}}
}
