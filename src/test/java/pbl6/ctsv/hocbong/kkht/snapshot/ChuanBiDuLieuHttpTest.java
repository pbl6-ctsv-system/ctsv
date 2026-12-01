package pbl6.ctsv.hocbong.kkht.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.Preview;
import pbl6.ctsv.hocbong.kkht.snapshot.controller.ChuanBiDuLieuController;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC/strict JSON/access; Auth/Foundation/TX/application service doubles. */
class ChuanBiDuLieuHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final ChuanBiDuLieuFacade facade=mock(ChuanBiDuLieuFacade.class);final ChotDuLieuService service=mock(ChotDuLieuService.class);
    MockMvc mvc;final String path="/api/ctsv/hoc-bong/kkht/dot-xet/7",tag="\"roundTag\"";final UUID key=UUID.randomUUID();
    final Header header=new Header("9007199254740993","7","10","21","41",1,"17","12","A".repeat(43),2,3,1,2,"READY","2026-12-01T00:00Z");
    @BeforeEach void setup(){
        for(String token:List.of("cv","student","admin")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,true)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(roles.findActiveGlobalRole(302,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
        mvc=MockMvcBuilders.standaloneSetup(new ChuanBiDuLieuController(auth,new HocBongAccess(manager,identities,roles),facade,service,new ObjectMapper()))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void confirmationCreatesOrReplaysTypedReceiptWithFreshRoundTag() throws Exception {
        for(boolean replay:List.of(false,true)){
            when(facade.xacNhan(any(),eq(7L),eq(tag),eq(key),any())).thenReturn(new Created(new Receipt(header,"\"newTag\""),replay));
            mvc.perform(post(path+"/hoc-phi/xac-nhan").header("Authorization","Bearer cv").header("If-Match",tag).header("Idempotency-Key",key.toString()).contentType("application/json").content("{\"academicSnapshotId\":\"41\",\"file\":null,\"previewRevision\":\""+"A".repeat(43)+"\"}"))
                .andExpect(status().is(replay?200:201)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Location",path+"/du-lieu-chuan-bi/"+header.id()))
                .andExpect(jsonPath("$.preparedInput.id").value(header.id())).andExpect(jsonPath("$.roundEtag").value("\"newTag\""));
        }
    }
    @Test void missingMoneyPreviewDoesNotPretendFinanceSourceOrZero() throws Exception {
        when(facade.xem(any(),eq(7L),eq(tag),any())).thenReturn(new Preview("7",tag,"41","A".repeat(43),null,null,"UNCONFIGURED",2,0,2,2,false,List.of(),0,20,2,List.of(),0));
        mvc.perform(post(path+"/hoc-phi/xem-truoc").header("Authorization","Bearer cv").header("If-Match",tag).contentType("application/json").content("{\"academicSnapshotId\":\"41\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sourceStatus").value("UNCONFIGURED")).andExpect(jsonPath("$.missingCount").value(2)).andExpect(jsonPath("$.canConfirm").value(false));
    }
    @Test void anonymousFailsBeforeReadingBodyOrIdentity() throws Exception {mvc.perform(post(path+"/hoc-phi/xem-truoc").content("bad")).andExpect(status().isUnauthorized());verifyNoInteractions(facade,service,identities);}
    @ParameterizedTest @ValueSource(strings={"student","admin"}) void missingCapabilityPrecedesMalformedIdFileAndBody(String token) throws Exception {
        mvc.perform(post(path.replace("/7","/bad")+"/hoc-phi/xem-truoc").header("Authorization","Bearer "+token).content("bad")).andExpect(status().isForbidden());verifyNoInteractions(facade,service);
    }
    @Test void rejectsUntrustedRowsWrongMediaDuplicateHeadersAndUnknownQueries() throws Exception {
        mvc.perform(post(path+"/hoc-phi/xem-truoc").header("Authorization","Bearer cv").contentType("application/json").content("{\"academicSnapshotId\":\"41\",\"rows\":[]}" )).andExpect(status().isBadRequest());
        mvc.perform(post(path+"/hoc-phi/xem-truoc").header("Authorization","Bearer cv").contentType("text/plain").content("{}" )).andExpect(status().isUnsupportedMediaType());
        mvc.perform(post(path+"/hoc-phi/xac-nhan").header("Authorization","Bearer cv").header("Idempotency-Key",key.toString(),key.toString()).contentType("application/json").content("{}" )).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/du-lieu-chuan-bi/1/sinh-vien").header("Authorization","Bearer cv").queryParam("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/du-lieu-chuan-bi").header("Authorization","Bearer cv").queryParam("fake","1")).andExpect(status().isBadRequest());verifyNoInteractions(facade,service);
    }
    @Test void staleContextUsesProblemAndCannotBeReportedAsSuccess() throws Exception {
        when(facade.xem(any(),anyLong(),anyString(),any())).thenThrow(new HocBongFailure(412,"VERSION_CONFLICT"));
        mvc.perform(post(path+"/hoc-phi/xem-truoc").header("Authorization","Bearer cv").header("If-Match",tag).contentType("application/json").content("{\"academicSnapshotId\":\"41\"}"))
            .andExpect(status().isPreconditionFailed()).andExpect(content().contentTypeCompatibleWith("application/problem+json")).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }
    @Test void wiringNeedsNoFinanceProviderOrHttpHelperBean(){
        try(var c=new org.springframework.context.annotation.AnnotationConfigApplicationContext()){
            c.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true")));
            c.registerBean(ObjectMapper.class,()->new ObjectMapper());c.registerBean(jakarta.persistence.EntityManager.class,()->mock(jakarta.persistence.EntityManager.class));c.registerBean(org.springframework.jdbc.core.JdbcTemplate.class,()->mock(org.springframework.jdbc.core.JdbcTemplate.class));
            c.registerBean(AuthAccess.class,()->auth);c.registerBean(HocBongAccess.class,()->new HocBongAccess(manager,identities,roles));
            c.registerBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class,()->mock(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class));
            c.registerBean(pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService.class,()->mock(pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService.class));
            c.registerBean(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class,()->mock(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class));
            c.registerBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository.class,()->mock(pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository.class));
            c.registerBean(pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService.class,()->mock(pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService.class));
            c.registerBean(HocVuHocBongSource.class,()->mock(HocVuHocBongSource.class));c.registerBean(AcademicSemesterSource.class,()->mock(AcademicSemesterSource.class));
            c.registerBean(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class,()->mock(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class));
            c.register(pbl6.ctsv.hocbong.kkht.hocphi.config.HocPhiConfiguration.class,pbl6.ctsv.hocbong.kkht.snapshot.config.ChuanBiDuLieuConfiguration.class,ChuanBiDuLieuController.class);c.refresh();
            assertThat(c.getBean(ChuanBiDuLieuController.class)).isNotNull();assertThat(c.getBeansOfType(pbl6.ctsv.hocbong.kkht.hocphi.api.NguonHocPhiAccess.class)).isEmpty();
        }
    }
    @Test void incompleteMoneyProblemIncludesStudentOutsideFirstPage() throws Exception {
        var p=new Preview("7",tag,"41","A".repeat(43),null,null,"UNCONFIGURED",101,100,1,1,false,List.of(),0,100,101,List.of(new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.Loi(null,"101","paidTuition","THIEU_HOC_PHI")),1);
        when(facade.xacNhan(any(),eq(7L),eq(tag),eq(key),any())).thenThrow(new pbl6.ctsv.hocbong.kkht.snapshot.validation.DuLieuHocPhiFailure(p));
        mvc.perform(post(path+"/hoc-phi/xac-nhan").header("Authorization","Bearer cv").header("If-Match",tag).header("Idempotency-Key",key.toString()).contentType("application/json").content("{\"academicSnapshotId\":\"41\",\"previewRevision\":\""+"A".repeat(43)+"\"}"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCount").value(1)).andExpect(jsonPath("$.errors[0].studentId").value("101"));
    }
}
