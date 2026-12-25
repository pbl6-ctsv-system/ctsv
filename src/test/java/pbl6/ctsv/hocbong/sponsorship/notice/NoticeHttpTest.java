package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.BieuMauAccess;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.notice.entity.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.*;

class NoticeHttpTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);final NoticeRepository repo=mock(NoticeRepository.class);
    final BieuMauAccess forms=mock(BieuMauAccess.class);final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final Map<UUID,NoticeRepository.CommandRecord> commands=new HashMap<>();
    final String base=NoticeController.BASE,student="/api/ctsv/hoc-bong/ca-nhan/tai-tro/thong-bao";
    NoticeService service;MockMvc mvc;Sponsor sponsor;SponsoredNotice notice;long revision=10;
    static final String BODY="""
        {"title":"HB A","content":"Nội dung","conditions":"Điều kiện","sponsorId":"1","academicYear":"2025-2026",
         "awardAmount":"7000000","annualThreshold":"5000000","formId":"2","opensAt":"2026-12-25T00:00Z","closesAt":"2026-12-26T00:00Z"}
        """;
    @BeforeEach void setup(){
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        for(String token:List.of("cv","editor","sv","other"))when(auth.verifyAccessToken(token)).thenReturn(new AuthAccess.Principal(token,UUID.randomUUID(),0));
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->{long u=i.getArgument(0);String p=i.getArgument(2);return u==301||u==302&&p.equals(MANAGE)?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);});
        when(authz.checkDynamic(any(),any(),eq(SELF))).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(forms.banPhatHanh(2,"TAI_TRO_HO_SO")).thenReturn(new BieuMauAccess.BanPhatHanh(2,"TAI_TRO_HO_SO","bm_a","Đăng ký",1,"{\"schemaVersion\":1,\"fields\":[]}","{\"schemaVersion\":1,\"fields\":{}}"));
        sponsor=new Sponsor();set(sponsor,"id",1L);set(sponsor,"rowVersion",bytes(1));sponsor.setName("Nhà tài trợ");sponsor.setContact("Nội bộ");sponsor.setActive(true);sponsor.setUpdatedAt(time());
        when(repo.sponsor(eq(1L),anyBoolean())).thenReturn(sponsor);
        notice=new SponsoredNotice();set(notice,"id",1L);set(notice,"rowVersion",bytes(1));
        notice.setTitle("HB A");notice.setContent("Nội dung");notice.setConditions("{\"schemaVersion\":1,\"text\":\"Điều kiện\"}");notice.setSponsorId(1);notice.setSponsorName("Nhà tài trợ");notice.setAcademicYear("2025-2026");notice.setAwardAmount(new java.math.BigDecimal("7000000"));notice.setAnnualThreshold(new java.math.BigDecimal("5000000"));notice.setFormId(2);notice.setOpensAt(time());notice.setClosesAt(time().plusDays(1));notice.setUpdatedAt(time());notice.setStatus("NHAP");
        when(repo.notice(eq(1L),anyBoolean())).thenReturn(notice);
        when(repo.sponsors(anyInt(),anyInt())).thenReturn(List.of(sponsor));when(repo.notices(any(),any(),anyInt(),anyInt())).thenReturn(List.of(notice));
        doAnswer(i->{Object r=i.getArgument(0);set(r,"id",1L);set(r,"rowVersion",bytes(++revision));return null;}).when(repo).save(any());
        when(repo.receipt(anyLong(),any())).thenAnswer(i->commands.get(i.getArgument(1,UUID.class)));
        doAnswer(i->{var e=i.getArgument(0,NhatKyHocBongWriter.SuKien.class);commands.put(e.correlationId(),(NoticeRepository.CommandRecord)e.duLieuSau());return null;}).when(audit).ghi(any());
        service=new NoticeService(repo,json,forms,authz,roles,audit,Clock.fixed(time().toInstant(),ZoneOffset.UTC));
        var access=new HocBongAccess(tx,identities,roles,authz);
        mvc=MockMvcBuilders.standaloneSetup(new NoticeController(auth,access,service,json),new NoticeController.Student(auth,access,service)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    private OffsetDateTime time(){return OffsetDateTime.parse("2026-12-25T00:00Z");}
    private static byte[] bytes(long v){return ByteBuffer.allocate(8).putLong(v).array();}
    private static void set(Object o,String f,Object v){ReflectionTestUtils.setField(o,f,v);}
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder r,String token){return r.header("Authorization","Bearer "+token).accept(MEDIA).with(q->{FoundationAuthzRequestContext.bindIdentity(q,new FoundationAuthzPort.UserIdentity(token.equals("cv")?301:token.equals("editor")?302:303,token.equals("sv")?501L:null,token.equals("sv")?null:901L));return q;});}
    private MockHttpServletRequestBuilder command(MockHttpServletRequestBuilder r,String body){return as(r,"cv").contentType("application/json").header("Idempotency-Key",UUID.randomUUID()).content(body);}
    private String tag(){return service.notice(1,new HocBongAccess.Actor(301,null,null)).etag();}
    @Test void authenticationStaffAndExactCapabilityBeforeData()throws Exception{
        mvc.perform(get(base+"/thong-bao").accept(MEDIA)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(base+"/thong-bao"),"sv")).andExpect(status().isForbidden());
        mvc.perform(as(get(base+"/thong-bao"),"other")).andExpect(status().isForbidden());verifyNoInteractions(repo);
    }
    @Test void wireCreateReadAndEtag()throws Exception{
        mvc.perform(command(post(base+"/thong-bao"),BODY)).andExpect(status().isCreated()).andExpect(jsonPath("notice.awardAmount").value("7000000")).andExpect(jsonPath("notice.form.id").value("2")).andExpect(header().string("Idempotency-Replayed","false"));
        mvc.perform(as(get(base+"/thong-bao/1"),"cv")).andExpect(status().isOk()).andExpect(header().string("ETag",tag())).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void staleMissingEtagAndInvalidBody()throws Exception{
        mvc.perform(command(put(base+"/thong-bao/1"),BODY)).andExpect(status().isPreconditionRequired());
        mvc.perform(command(put(base+"/thong-bao/1"),BODY).header("If-Match","\"old\"")).andExpect(status().isPreconditionFailed());
        mvc.perform(command(post(base+"/thong-bao"),BODY.replace("7000000","-1"))).andExpect(status().isBadRequest());
    }
    @Test void publishNeedsItsOwnPermissionAndRejectsNonEmptyBody()throws Exception{
        mvc.perform(as(post(base+"/thong-bao/1/dang"),"editor").contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(command(post(base+"/thong-bao/1/dang"),"{\"x\":1}").header("If-Match",tag())).andExpect(status().isBadRequest());
    }
    @Test void publishHideAndStudentVisibility()throws Exception{
        mvc.perform(as(get(student+"/1"),"sv")).andExpect(status().isNotFound());
        mvc.perform(command(post(base+"/thong-bao/1/dang"),"{}").header("If-Match",tag())).andExpect(status().isOk()).andExpect(jsonPath("notice.accepting").value(true));
        mvc.perform(as(get(student+"/1"),"sv")).andExpect(status().isOk()).andExpect(jsonPath("contact").doesNotExist()).andExpect(jsonPath("annualThreshold").doesNotExist());
        mvc.perform(command(post(base+"/thong-bao/1/an"),"{}").header("If-Match",tag())).andExpect(status().isOk());
        mvc.perform(as(get(student+"/1"),"sv")).andExpect(status().isNotFound());
    }
    @Test void expiredNoticeStaysReadableButCannotBePublishedAgain()throws Exception{
        notice.setClosesAt(time());notice.setStatus("DANG_HIEN");
        mvc.perform(as(get(student+"/1"),"sv")).andExpect(status().isOk()).andExpect(jsonPath("accepting").value(false));notice.setStatus("DA_AN");
        mvc.perform(command(post(base+"/thong-bao/1/dang"),"{}").header("If-Match",tag())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("NOTICE_DEADLINE_PASSED"));
    }
    @Test void firstIntakeLocksTermsButCanStillHide()throws Exception{
        notice.setStatus("DANG_HIEN");service.chotCanCuTiepNhan(1);
        mvc.perform(command(put(base+"/thong-bao/1"),BODY).header("If-Match",tag())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("NOTICE_IN_USE"));
        mvc.perform(command(post(base+"/thong-bao/1/an"),"{}").header("If-Match",tag())).andExpect(status().isOk());
    }
    @Test void sameKeyReplaysBeforeCasButDifferentPayloadConflicts()throws Exception{
        var key=UUID.randomUUID().toString();String original=tag();
        var first=as(put(base+"/thong-bao/1"),"cv").contentType("application/json").content(BODY).header("If-Match",original).header("Idempotency-Key",key);
        mvc.perform(first).andExpect(status().isOk());
        mvc.perform(as(put(base+"/thong-bao/1"),"cv").contentType("application/json").content(BODY).header("If-Match",original).header("Idempotency-Key",key)).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));
        mvc.perform(as(put(base+"/thong-bao/1"),"cv").contentType("application/json").content(BODY.replace("HB A","HB B")).header("If-Match",original).header("Idempotency-Key",key)).andExpect(status().isConflict());
        verify(audit,times(1)).ghi(any());
    }
    @Test void inactiveSponsorAndUnpublishedFormCannotBeBound()throws Exception{
        sponsor.setActive(false);mvc.perform(command(post(base+"/thong-bao"),BODY)).andExpect(status().isConflict());sponsor.setActive(true);
        when(forms.banPhatHanh(2,"TAI_TRO_HO_SO")).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(409,"FORM_NOT_PUBLISHED"));
        mvc.perform(command(post(base+"/thong-bao"),BODY)).andExpect(status().isConflict());
    }
    @Test void boundedStrictQueriesAndNoStudentMutation()throws Exception{
        mvc.perform(as(get(base+"/thong-bao").param("size","51"),"cv")).andExpect(status().isBadRequest());
        mvc.perform(as(get(base+"/thong-bao").param("status","BOGUS"),"cv")).andExpect(status().isBadRequest());
        mvc.perform(as(post(student),"sv").contentType("application/json").content(BODY)).andExpect(status().isMethodNotAllowed());
    }
}
