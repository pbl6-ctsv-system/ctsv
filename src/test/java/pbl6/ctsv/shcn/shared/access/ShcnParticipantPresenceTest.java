package pbl6.ctsv.shcn.shared.access;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ShcnParticipantPresenceTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final ShcnParticipantRolePort roles=mock(ShcnParticipantRolePort.class);final FoundationSyncReadPort gate=mock(FoundationSyncReadPort.class);
 final ShcnParticipantPresence reader=new ShcnParticipantPresence(jdbc,roles,"SIS",gate);
 @Test void unverifiedBaselineFailsBeforeAnySourceRows(){when(gate.acquireVerifiedSnapshotGate(anySet())).thenThrow(new FoundationSyncReadPort.ReadUnavailable("SYNC_BASELINE_REQUIRED","synthetic"));assertThatThrownBy(()->reader.resolve(new UserIdentity(7,11L,null))).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(jdbc,roles);}
 @Test void configuredSourceCannotDifferFromVerifiedSnapshot(){when(gate.acquireVerifiedSnapshotGate(anySet())).thenReturn(new FoundationSyncReadPort.VerifiedSourceContext(5,UUID.randomUUID(),null));when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(9L));assertThatThrownBy(()->reader.resolve(new UserIdentity(7,null,13L))).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(roles);}
 @Test void formerTeacherKeepsHistoryWithoutActiveClass(){when(gate.acquireVerifiedSnapshotGate(anySet())).thenReturn(new FoundationSyncReadPort.VerifiedSourceContext(5,UUID.randomUUID(),null));when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(5L));when(roles.resolveStaffIdentity(7)).thenReturn(Optional.of(new ShcnParticipantRolePort.StaffIdentity(13,7,"CB13","Synthetic",null)));when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(5L),eq("CB13"))).thenReturn(true);assertThat(reader.resolve(new UserIdentity(7,null,13L))).isEqualTo(new ShcnParticipantPresence.Presence(false,false,true,true));var ordered=inOrder(gate,jdbc,roles);ordered.verify(gate).acquireVerifiedSnapshotGate(anySet());ordered.verify(jdbc).query(anyString(),any(RowMapper.class),eq("SIS"));ordered.verify(roles).resolveStaffIdentity(7);}
 @Test void pinnedUnfinishedSignatureKeepsAReplacedTeacherActive(){
  when(gate.acquireVerifiedSnapshotGate(anySet())).thenReturn(new FoundationSyncReadPort.VerifiedSourceContext(5,UUID.randomUUID(),null));
  when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(5L));
  when(roles.resolveStaffIdentity(7)).thenReturn(Optional.of(new ShcnParticipantRolePort.StaffIdentity(13,7,"CB13","Synthetic",null)));
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(5L),eq("CB13"))).thenReturn(true);
  when(jdbc.queryForObject(contains("b.trang_thai='CHO_GVCN_KY'"),eq(Boolean.class),eq(5L),eq(5L),eq(7L),eq("CB13"))).thenReturn(true);
  assertThat(reader.resolve(new UserIdentity(7,null,13L))).isEqualTo(new ShcnParticipantPresence.Presence(false,false,true,false));
 }

}
