package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningRepository;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real policy/adapter wiring; SQL is mocked, not an integration database claim. */
class ShcnSecretaryPolicyWiringTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnFacultyHeadSource heads=mock(ShcnFacultyHeadSource.class);
 final ShcnFacultyAccess faculty=new ShcnFacultyAccess(heads,authz,id->id==7?List.of(new ShcnSecretarySource.Duty(7,13,9,"118")):List.of());
 final ShcnParticipantPresence presence=mock(ShcnParticipantPresence.class);
 final ShcnParticipantAuthorization authority=new ShcnParticipantAuthorization(authz,presence,faculty);
 final ShcnRecommendationAccess recommendations=mock(ShcnRecommendationAccess.class);
 final FoundationAccess.Identity who=new FoundationAccess.Identity(7,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
 final ObjectMapper json=new ObjectMapper();
 final XemLichRepository participants=new XemLichRepository(jdbc,json,"DEV-SIS-SYNC",authority);
 final JdbcShcnParticipantRoleAdapter roles=new JdbcShcnParticipantRoleAdapter(jdbc,json,"DEV-SIS-SYNC","ctsv",faculty);
 final BaoCaoKhoaRepository reports=new BaoCaoKhoaRepository(mock(EntityManager.class),jdbc,json,mock(BienBanLopRepository.class),recommendations,faculty);
 final BaoCaoKhoaSigningRepository signing=new BaoCaoKhoaSigningRepository(jdbc,recommendations,faculty);
 @BeforeEach void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);when(presence.resolve(any())).thenReturn(new ShcnParticipantPresence.Presence(false,false,false,false));when(authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.manage")).thenReturn(AuthorizationDecision.allow());}
 @AfterEach void end(){TransactionSynchronizationManager.clear();}
 @Test void SK05_allSecretaryConsumersUseTheSameExactFacultyAndSinglePermission(){
  var grants=participants.permissions(who);assertThat(grants.faculty()).containsExactlyInAnyOrder("shcn.bienBanLop.read","shcn.baoCaoKhoa.read");
  assertThat(grants.global()).isEmpty();assertThat(grants.lecturerSign()).isFalse();assertThat(grants.presidentManage()).isFalse();
  assertThat(participants.secretaryMinutesScopes(who)).containsExactly("118");
  assertThat(reports.permissions(who).prepare()).isTrue();assertThat(reports.permissions(who).read()).isTrue();
  assertThat(reports.secretaryScopes(who,5)).containsExactly("118");
  for(String permission:List.of("shcn.bienBanLop.read","shcn.baoCaoKhoa.read","shcn.baoCaoKhoa.prepare","shcn.baoCaoKhoa.signThuKy"))assertThat(roles.resolveFacultyRoleScopes(7,permission)).containsExactly("118");
  assertThat(signing.facultyScopes(who,5,"shcn_thu_ky_khoa","shcn.baoCaoKhoa.signThuKy")).containsExactly("118");
  assertThat(signing.facultyReader(who,5,"102")).isFalse();assertThat(faculty.assignments(who).khoa()).isEmpty();assertThat(faculty.reportScopes(7)).isEmpty();verifyNoInteractions(jdbc);
 }
 @Test void SK02_killSwitchClosesEverySecretaryConsumerWithoutLegacyFallback(){
  when(authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.manage")).thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
  assertThat(participants.permissions(who).faculty()).isEmpty();assertThat(participants.secretaryMinutesScopes(who)).isEmpty();
  assertThat(reports.permissions(who).read()).isFalse();assertThat(reports.permissions(who).prepare()).isFalse();
  assertThat(roles.resolveFacultyRoleScopes(7,"shcn.baoCaoKhoa.prepare")).isEmpty();
  assertThat(signing.facultyReader(who,5,"118")).isFalse();verifyNoInteractions(jdbc);
 }
 @Test void SK02_unknownMarkersCannotTurnManageIntoOtherDuties(){assertThat(roles.resolveFacultyRoleScopes(7,"shcn.phanCongKhoa.manage")).isEmpty();assertThat(signing.facultyScopes(who,5,"shcn_thu_ky_khoa","shcn.baoCaoKhoa.signTruongKhoa")).isEmpty();verifyNoInteractions(jdbc);}
}
