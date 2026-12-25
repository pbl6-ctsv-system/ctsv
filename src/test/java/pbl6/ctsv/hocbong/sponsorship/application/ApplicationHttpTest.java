package pbl6.ctsv.hocbong.sponsorship.application;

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
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.entity.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.*;

class ApplicationHttpTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);final ApplicationRepository repo=mock(ApplicationRepository.class);
    final ThongBaoTaiTroAccess notices=mock(ThongBaoTaiTroAccess.class);final BieuMauAccess forms=mock(BieuMauAccess.class);final TepHocBongAccess files=mock(TepHocBongAccess.class);final StudentClassSource profiles=mock(StudentClassSource.class);final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final Map<UUID,ApplicationRepository.CommandRecord> commands=new HashMap<>();final List<ApplicationAttachment> links=new ArrayList<>();
    ApplicationService service;MockMvc mvc;SponsoredApplication root;ApplicationSubmission submission;long version=10;
    static final String BASE=ApplicationController.BASE,BODY="{\"formId\":\"2\",\"answers\":{\"name\":\"Nguyễn A\"},\"files\":[]}";
    @BeforeEach void setup(){
        for(String token:List.of("sv","other","staff"))when(auth.verifyAccessToken(token)).thenReturn(new AuthAccess.Principal(token,UUID.randomUUID(),0));
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(authz.checkDynamic(any(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(roles.findActiveDynamicRole(any())).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(notices.chotCanCuTiepNhan(1)).thenReturn(new ThongBaoTaiTroAccess.CanCu(1,2,"2026-2027","7000000","5000000","{\"schemaVersion\":1,\"text\":\"Điều kiện\"}","HB ABC","Quỹ ABC"));
        when(forms.banPhatHanh(2,"TAI_TRO_HO_SO")).thenReturn(new BieuMauAccess.BanPhatHanh(2,"TAI_TRO_HO_SO","bm_a","Đăng ký",1,"{\"schemaVersion\":1,\"fields\":[{\"code\":\"name\",\"label\":\"Họ tên\",\"type\":\"TEXT\"},{\"code\":\"proof\",\"label\":\"Minh chứng\",\"type\":\"FILE\"}]}","{}"));
        when(forms.kiemTra(eq(2L),anyString(),any())).thenReturn(new BieuMauAccess.KiemTra(true,List.of()));
        when(profiles.profile(501)).thenReturn(new StudentClassSource.Profile(501,"10223001","Nguyễn A","23T_DT","Công nghệ Thông tin",true));
        when(repo.own(anyLong(),anyLong(),anyBoolean())).thenAnswer(i->{if(root==null||i.getArgument(0,Long.class)!=77||i.getArgument(1,Long.class)!=501)throw new HocBongFailure(404,"NOT_FOUND");return root;});
        when(repo.latest(anyLong())).thenAnswer(i->submission);when(repo.attachments(anyLong())).thenReturn(links);
        when(repo.byNotice(anyLong(),anyLong())).thenAnswer(i->root!=null&&i.getArgument(0,Long.class)==1&&i.getArgument(1,Long.class)==501?Optional.of(root):Optional.empty());
        when(repo.list(anyLong(),anyInt(),anyInt())).thenAnswer(i->root==null?List.of():List.of(root));
        doAnswer(i->{Object row=i.getArgument(0);if(row instanceof SponsoredApplication r){root=r;ReflectionTestUtils.setField(r,"id",77L);ReflectionTestUtils.setField(r,"rowVersion",ByteBuffer.allocate(8).putLong(++version).array());}else if(row instanceof ApplicationSubmission s){submission=s;ReflectionTestUtils.setField(s,"id",88L);}else{links.add((ApplicationAttachment)row);ReflectionTestUtils.setField(row,"id",99L);}return null;}).when(repo).save(any());
        when(repo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?commands.get(i.getArgument(1,UUID.class)):null);
        doAnswer(i->{var e=i.getArgument(0,NhatKyHocBongWriter.SuKien.class);commands.put(e.correlationId(),(ApplicationRepository.CommandRecord)e.duLieuSau());return null;}).when(audit).ghi(any());
        service=new ApplicationService(repo,json,notices,forms,files,profiles,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"),ZoneOffset.UTC));
        mvc=MockMvcBuilders.standaloneSetup(new ApplicationController(auth,new HocBongAccess(tx,identities,roles,authz),service,json)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder r,String token){return r.header("Authorization","Bearer "+token).accept(MEDIA).with(q->{FoundationAuthzRequestContext.bindIdentity(q,new FoundationAuthzPort.UserIdentity(token.equals("other")?302:301,token.equals("staff")?null:token.equals("other")?502L:501L,token.equals("staff")?901L:null));return q;});}
    private MockHttpServletRequestBuilder command(MockHttpServletRequestBuilder r,String body,String key){return as(r,"sv").contentType("application/json").header("Idempotency-Key",key).content(body);}
    private void submit()throws Exception{mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isCreated());}
    private String tag(){return service.get(77,new HocBongAccess.Actor(301,501L,null)).etag();}
    @Test void onlyTrustedStudentWithDynamicCapabilitiesCanReadOrWrite()throws Exception{
        mvc.perform(get(BASE+"/ho-so").accept(MEDIA)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(BASE+"/ho-so"),"staff")).andExpect(status().isForbidden());
        when(authz.checkDynamic(any(),any(),eq(INTERACT))).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isForbidden());verifyNoInteractions(repo);
    }
    @Test void submitPinsFormProfileAndReturnsStrongEtag()throws Exception{
        submit();mvc.perform(as(get(BASE+"/ho-so/77"),"sv")).andExpect(status().isOk()).andExpect(header().string("ETag",tag())).andExpect(jsonPath("formId").value("2")).andExpect(jsonPath("profile.className").value("23T_DT")).andExpect(jsonPath("studentId").value("501")).andExpect(jsonPath("answers.name").value("Nguyễn A"));
        verify(notices).chotCanCuTiepNhan(1);verify(audit).ghi(any());
        mvc.perform(as(get(BASE+"/ho-so/theo-thong-bao/1"),"sv")).andExpect(status().isOk()).andExpect(jsonPath("id").value("77"));
        mvc.perform(as(get(BASE+"/ho-so/theo-thong-bao/1"),"other")).andExpect(status().isNotFound());
    }
    @Test void otherStudentCannotReadWithdrawOrLookup()throws Exception{
        submit();mvc.perform(as(get(BASE+"/ho-so/77"),"other")).andExpect(status().isNotFound());
        mvc.perform(as(post(BASE+"/ho-so/77/rut"),"other").contentType("application/json").content("{\"reason\":\"Rút\"}").header("Idempotency-Key",UUID.randomUUID()).header("If-Match",tag())).andExpect(status().isNotFound());
        mvc.perform(as(get(BASE+"/ho-so/lenh/"+commands.keySet().iterator().next()),"other")).andExpect(status().isNotFound());
    }
    @Test void duplicateInitialSubmissionIsRejected()throws Exception{when(repo.exists(1,501)).thenReturn(true);mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("APPLICATION_EXISTS"));verify(repo,never()).save(any());}
    @Test void unknownSubmitCanLookupAndReplayAfterWindowCloses()throws Exception{
        var key=UUID.randomUUID().toString();mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,key)).andExpect(status().isCreated());
        when(notices.chotCanCuTiepNhan(1)).thenThrow(new HocBongFailure(409,"NOTICE_NOT_ACCEPTING"));
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,key)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","true"));
        mvc.perform(as(get(BASE+"/ho-so/lenh/"+key),"sv")).andExpect(status().isOk()).andExpect(jsonPath("operation").value("submit"));verify(audit,times(1)).ghi(any());
    }
    @Test void keyReuseDifferentBodyAndChangedFormAreRejected()throws Exception{
        var key=UUID.randomUUID().toString();mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,key)).andExpect(status().isCreated());
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY.replace("Nguyễn A","B"),key)).andExpect(status().isConflict()).andExpect(jsonPath("code").value("KEY_REUSED"));
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY.replace("\"2\"","\"3\""),UUID.randomUUID().toString())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("FORM_CHANGED"));
    }
    @Test void missingInvalidProfileOrAnswerPreventsSubmission()throws Exception{
        when(profiles.profile(501)).thenReturn(new StudentClassSource.Profile(501,"10223001","A",null,null,false));mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isConflict());
        when(forms.kiemTra(eq(2L),anyString(),any())).thenReturn(new BieuMauAccess.KiemTra(false,List.of(new BieuMauAccess.Loi("name","REQUIRED","Nhập họ tên"))));mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isBadRequest());verify(repo,never()).save(any());
    }
    @Test void missingExtraOrForeignFileCannotBeBound()throws Exception{
        String missing="{\"formId\":\"2\",\"answers\":{\"proof\":[\"9\"]},\"files\":[]}";
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),missing,UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        String body=missing.replace("\"files\":[]","\"files\":[{\"fieldCode\":\"proof\",\"fileId\":\"9\",\"sha256\":\""+"a".repeat(64)+"\"}]");
        when(files.requireBindableForStudent(any(),eq(9L),anyString())).thenThrow(new HocBongFailure(404,"NOT_FOUND"));mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),body,UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }
    @Test void withdrawalUsesCasAndNoticeFenceWithoutCheckingIntake()throws Exception{
        submit();String key=UUID.randomUUID().toString(),original=tag();
        mvc.perform(command(post(BASE+"/ho-so/77/rut"),"{\"reason\":\"Không tham gia\"}",key).header("If-Match",original)).andExpect(status().isOk()).andExpect(jsonPath("status").value("DA_RUT"));
        mvc.perform(command(post(BASE+"/ho-so/77/rut"),"{\"reason\":\"Không tham gia\"}",key).header("If-Match",original)).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));verify(notices).kiemTraDuocRut(1);verify(notices,times(1)).chotCanCuTiepNhan(1);
    }
    @Test void missingStaleEtagAndWithdrawalLockBlockChanges()throws Exception{
        submit();mvc.perform(command(post(BASE+"/ho-so/77/rut"),"{\"reason\":\"Rút\"}",UUID.randomUUID().toString())).andExpect(status().isPreconditionRequired());
        mvc.perform(command(post(BASE+"/ho-so/77/rut"),"{\"reason\":\"Rút\"}",UUID.randomUUID().toString()).header("If-Match","\"old\"")).andExpect(status().isPreconditionFailed());
        doThrow(new HocBongFailure(409,"WITHDRAWAL_LOCKED")).when(notices).kiemTraDuocRut(1);
        mvc.perform(command(post(BASE+"/ho-so/77/rut"),"{\"reason\":\"Rút\"}",UUID.randomUUID().toString()).header("If-Match",tag())).andExpect(status().isConflict());assertThat(root.getStatus()).isEqualTo("DA_NOP");
    }
    @Test void boundedPageAndStrictJsonPreventUntrustedIdentityFields()throws Exception{
        mvc.perform(as(get(BASE+"/ho-so").param("size","51"),"sv")).andExpect(status().isBadRequest());
        mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY.replace("\"formId\"","\"studentId\":\"502\",\"formId\""),UUID.randomUUID().toString())).andExpect(status().isBadRequest());
    }
}
