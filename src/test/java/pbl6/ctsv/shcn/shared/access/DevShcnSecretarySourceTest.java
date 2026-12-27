package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.sql.ResultSet;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DevShcnSecretarySourceTest {
 @TempDir Path directory;
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);
 final FoundationSyncReadPort gate=mock(FoundationSyncReadPort.class);
 final ObjectMapper json=new ObjectMapper();
 final Instant now=Instant.parse("2026-12-27T00:00:00Z");
 MockEnvironment env;Path file;
 @BeforeEach void setup()throws Exception {
  TransactionSynchronizationManager.setActualTransactionActive(true);
  file=directory.resolve("secretaries.json");env=new MockEnvironment();env.setActiveProfiles("dev");
  env.withProperty("ctsv.shcn.secretary.dev.enabled","true").withProperty("ctsv.shcn.secretary.dev.assignments-file",file.toString())
   .withProperty("ctsv.shcn.phan-cong-khoa.source-code","DEV-SIS-SYNC").withProperty("ctsv.auth.issuer","https://127.0.0.1:8443");
  when(gate.acquireVerifiedSnapshotGate(Set.of("staff","units"))).thenReturn(new FoundationSyncReadPort.VerifiedSourceContext(5,UUID.randomUUID(),null));
  when(jdbc.queryForObject(anyString(),eq(Integer.class))).thenReturn(1);
  var row=mock(ResultSet.class);when(row.getLong(1)).thenReturn(7L);when(row.getLong(2)).thenReturn(13L);when(row.getLong(3)).thenReturn(9L);when(row.getString(4)).thenReturn("CNTT");
  when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<ShcnSecretarySource.Duty>>any(),any(Object[].class))).thenAnswer(c->List.of(c.getArgument(1,RowMapper.class).mapRow(row,0)));
  write(List.of(entry(7,13,9,"2026-12-01T00:00:00Z","2027-01-01T00:00:00Z",true)));
 }
 @AfterEach void clear(){TransactionSynchronizationManager.clear();}
 Map<String,Object> entry(long user,long staff,long unit,String from,String until,boolean active){return Map.of("userId",user,"staffId",staff,"unitId",unit,"validFrom",from,"validUntil",until,"active",active);}
 void write(List<?> entries)throws Exception{json.writeValue(file.toFile(),Map.of("package","ctsv.shcn.secretary.dev.v1","database","ctsv_dev","sourceCode","DEV-SIS-SYNC","assignments",entries));}
 DevShcnSecretarySource reader(){return new DevShcnSecretarySource(jdbc,gate,json,env,Clock.fixed(now,ZoneOffset.UTC));}
 @Test void SK03_disabledSimulationDoesNotReadAFileOrDatabase(){env.withProperty("ctsv.shcn.secretary.dev.enabled","false");assertThat(reader().resolve(7)).isEmpty();verifyNoInteractions(jdbc,gate);}
 @Test void SK03_enabledSimulationOutsideDevOrOnAnotherSourceIsRejected(){env.setActiveProfiles("production");assertThatThrownBy(this::reader).isInstanceOf(IllegalStateException.class);env.setActiveProfiles("dev","prod");assertThatThrownBy(this::reader).isInstanceOf(IllegalStateException.class);env.setActiveProfiles("dev");env.withProperty("ctsv.shcn.phan-cong-khoa.source-code","SIS");assertThatThrownBy(this::reader).isInstanceOf(IllegalStateException.class);}
 @Test void SK03_onlyTheVerifiedAccountStaffAndExactCurrentFacultyCanSupplyDuty(){
  assertThat(reader().resolve(7)).containsExactly(new ShcnSecretarySource.Duty(7,13,9,"CNTT"));
  var order=inOrder(gate,jdbc);order.verify(gate).acquireVerifiedSnapshotGate(Set.of("staff","units"));order.verify(jdbc).queryForObject(anyString(),eq(Integer.class));
  order.verify(jdbc).query(argThat(sql->sql.contains("c.nguoi_dung_id=?")&&sql.contains("c.id=? AND f.id=?")&&sql.contains("c.het_hieu_luc_nguon")&&sql.contains("a.TrangThai=1")&&sql.contains("CV1209")),any(RowMapper.class),eq("DEV-SIS-SYNC"),eq(5L),eq(7L),eq(13L),eq(9L),eq("https://127.0.0.1:8443"));
 }
 @Test void SK03_expiredFutureInactiveOrUnrelatedDutiesDoNotQueryStaff()throws Exception {
  for(var e:List.of(entry(7,13,9,"2026-01-01T00:00:00Z",now.toString(),true),entry(7,13,9,"2027-01-01T00:00:00Z","2027-02-01T00:00:00Z",true),entry(7,13,9,"2026-01-01T00:00:00Z","2027-01-01T00:00:00Z",false),entry(8,14,9,"2026-01-01T00:00:00Z","2027-01-01T00:00:00Z",true))){write(List.of(e));assertThat(reader().resolve(7)).isEmpty();}verifyNoInteractions(jdbc,gate);
 }
 @Test void SK03_wrongDatabaseOrOwnershipFailsClosedBeforeStaffQuery(){when(jdbc.queryForObject(anyString(),eq(Integer.class))).thenReturn(0);assertThatThrownBy(()->reader().resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verify(jdbc,never()).query(anyString(),any(RowMapper.class),any(Object[].class));}
 @Test void SK03_movedRetiredDeletedOrUnlinkedStaffProducesNoDuty(){when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenReturn(List.of());assertThat(reader().resolve(7)).isEmpty();}
 @Test void SK03_duplicateOverlappingAssignmentsAreRejected()throws Exception{write(List.of(entry(7,13,9,"2026-01-01T00:00:00Z","2027-01-01T00:00:00Z",true),entry(8,14,9,"2026-01-01T00:00:00Z","2027-01-01T00:00:00Z",true)));assertThatThrownBy(()->reader().resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(jdbc,gate);}
 @Test void SK03_missingMalformedOrDuplicateJsonKeysAreNotAnEmptySuccess()throws Exception{Files.writeString(file,"{\"package\":\"a\",\"package\":\"b\"}");assertThatThrownBy(()->reader().resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);Files.delete(file);assertThatThrownBy(()->reader().resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);}
 @Test void SK03_revokingTheFileEntryTakesEffectWithoutRestart()throws Exception{var reader=reader();assertThat(reader.resolve(7)).hasSize(1);write(List.of());assertThat(reader.resolve(7)).isEmpty();}
 @Test void SK03_sourceOutageIsNotReplacedByCachedOrInventedDuties(){when(gate.acquireVerifiedSnapshotGate(any())).thenThrow(new FoundationSyncReadPort.ReadUnavailable("SYNC_BASELINE_REQUIRED","fixture"));assertThatThrownBy(()->reader().resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(jdbc);}
}
