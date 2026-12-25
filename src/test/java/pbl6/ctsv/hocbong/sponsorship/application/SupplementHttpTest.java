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

class SupplementHttpTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);final ApplicationRepository repo=mock(ApplicationRepository.class);
    final ThongBaoTaiTroAccess notices=mock(ThongBaoTaiTroAccess.class);final BieuMauAccess forms=mock(BieuMauAccess.class);final TepHocBongAccess files=mock(TepHocBongAccess.class);final StudentClassSource profiles=mock(StudentClassSource.class);final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final Map<UUID,ApplicationRepository.CommandRecord> commands=new HashMap<>();final List<ApplicationAttachment> links=new ArrayList<>();
    final SupplementRepository supplementRepo=mock(SupplementRepository.class);final List<SupplementRequest> requests=new ArrayList<>();final List<ApplicationSubmission> submissions=new ArrayList<>();final Map<UUID,SupplementRepository.CommandRecord> supplementCommands=new HashMap<>();SupplementService supplements;
    ApplicationService service;MockMvc mvc;SponsoredApplication root;ApplicationSubmission submission;long version=10;
    static final String BASE=ApplicationController.BASE,BODY="{\"formId\":\"2\",\"answers\":{\"name\":\"Nguyễn A\"},\"files\":[]}";
    @BeforeEach void setup()throws Exception{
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
        doAnswer(i->{Object row=i.getArgument(0);if(row instanceof SponsoredApplication r){root=r;ReflectionTestUtils.setField(r,"id",77L);ReflectionTestUtils.setField(r,"rowVersion",ByteBuffer.allocate(8).putLong(++version).array());}else if(row instanceof ApplicationSubmission s){submission=s;ReflectionTestUtils.setField(s,"id",87L+s.getNumber());submissions.add(s);}else if(row instanceof SupplementRequest r){if(r.getId()==null){ReflectionTestUtils.setField(r,"id",100L+requests.size());requests.add(r);}}else{links.add((ApplicationAttachment)row);ReflectionTestUtils.setField(row,"id",99L);}return null;}).when(repo).save(any());
        when(repo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?commands.get(i.getArgument(1,UUID.class)):null);
        doAnswer(i->{var e=i.getArgument(0,NhatKyHocBongWriter.SuKien.class);if(e.duLieuSau() instanceof ApplicationRepository.CommandRecord record)commands.put(e.correlationId(),record);else supplementCommands.put(e.correlationId(),(SupplementRepository.CommandRecord)e.duLieuSau());return null;}).when(audit).ghi(any());
        service=new ApplicationService(repo,json,notices,forms,files,profiles,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"),ZoneOffset.UTC));
        when(authz.checkManagement(anyLong(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(75)));
        when(supplementRepo.root(eq(77L),anyBoolean())).thenAnswer(i->root);
        when(supplementRepo.requests(77)).thenAnswer(i->requests.reversed());
        when(supplementRepo.submissions(77)).thenAnswer(i->submissions.reversed());
        when(supplementRepo.submission(eq(77L),anyInt())).thenAnswer(i->submissions.stream().filter(v->v.getNumber()==i.getArgument(1,Integer.class)).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND")));
        when(supplementRepo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?supplementCommands.get(i.getArgument(1,UUID.class)):null);
        supplements=new SupplementService(supplementRepo,repo,service,json,notices,forms,files,profiles,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T01:00:00Z"),ZoneOffset.UTC));
        mvc=MockMvcBuilders.standaloneSetup(new ApplicationController(auth,new HocBongAccess(tx,identities,roles,authz),service,json),new SupplementController(auth,new HocBongAccess(tx,identities,roles,authz),supplements,json)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
        initialSubmit();
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder r,String token){return r.header("Authorization","Bearer "+token).accept(MEDIA).with(q->{FoundationAuthzRequestContext.bindIdentity(q,new FoundationAuthzPort.UserIdentity(token.equals("other")?302:301,token.equals("staff")?null:token.equals("other")?502L:501L,token.equals("staff")?901L:null));return q;});}
    private MockHttpServletRequestBuilder command(MockHttpServletRequestBuilder r,String body,String key){return as(r,"sv").contentType("application/json").header("Idempotency-Key",key).content(body);}
    private void initialSubmit()throws Exception{mvc.perform(command(post(BASE+"/thong-bao/1/nop-ho-so"),BODY,UUID.randomUUID().toString())).andExpect(status().isCreated());}
    private String tag(){return service.get(77,new HocBongAccess.Actor(301,501L,null)).etag();}
    static final String M=SupplementController.MANAGEMENT,P=SupplementController.PERSONAL,SM=SupplementDtos.MEDIA;
    static final String REQUEST="{\"content\":\"Bổ sung CCCD\",\"deadline\":\"2026-12-30T00:00:00Z\"}";
    private MockHttpServletRequestBuilder read(String path,String token){return as(get(path),token).with(req->{req.removeHeader("Accept");req.addHeader("Accept",SM);return req;});}
    private MockHttpServletRequestBuilder write(String path,String body,String key,String etag,String token){var r=as(post(path),token).with(req->{req.removeHeader("Accept");req.addHeader("Accept",SM);return req;}).contentType("application/json").content(body).header("Idempotency-Key",key);return etag==null?r:r.header("If-Match",etag);}
    private String request()throws Exception{var r=mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST,UUID.randomUUID().toString(),tag(),"staff")).andExpect(status().isCreated()).andReturn();return r.getResponse().getHeader("ETag");}
    @Test void cvRequestAndStudentResponseReturnVersionedWorkspaceAndHistoricalForm()throws Exception{
        String next=request();mvc.perform(read(P+"/ho-so/77/bo-sung","sv")).andExpect(status().isOk()).andExpect(jsonPath("requests[0].canRespond").value(true));
        mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/100/nop",BODY,UUID.randomUUID().toString(),next,"sv")).andExpect(status().isCreated()).andExpect(jsonPath("submissions[0].number").value(2)).andExpect(jsonPath("requests[0].status").value("DA_BO_SUNG"));
        mvc.perform(read(P+"/ho-so/77/lan-nop/1","sv")).andExpect(status().isOk()).andExpect(jsonPath("number").value(1)).andExpect(jsonPath("form.id").value("2"));
    }
    @Test void requestReplayBeforeEtagAndChangedBodyConflict()throws Exception{
        String before=tag(),key=UUID.randomUUID().toString();mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST,key,before,"staff")).andExpect(status().isCreated());
        mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST,key,before,"staff")).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));
        mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST.replace("CCCD","Điểm"),key,before,"staff")).andExpect(status().isConflict()).andExpect(jsonPath("code").value("KEY_REUSED"));
        mvc.perform(read(M+"/ho-so/lenh-bo-sung/"+key,"staff")).andExpect(status().isOk()).andExpect(jsonPath("operation").value("request"));
    }
    @Test void dynamicOwnerAndManagementCapabilitiesAreIndependent()throws Exception{
        mvc.perform(read(P+"/ho-so/77/bo-sung","other")).andExpect(status().isNotFound());mvc.perform(read(P+"/ho-so/77/bo-sung","staff")).andExpect(status().isForbidden());
        when(authz.checkManagement(anyLong(),any(),eq(SupplementDtos.MANAGE))).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(read(M+"/ho-so/77/bo-sung","staff")).andExpect(status().isForbidden());mvc.perform(read(P+"/ho-so/77/bo-sung","sv")).andExpect(status().isOk());
    }
    @Test void strictBodyKeysMediaAndRootPreconditions()throws Exception{
        mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST,UUID.randomUUID().toString(),null,"staff")).andExpect(status().isPreconditionRequired());
        mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST,UUID.randomUUID().toString(),"\"old\"","staff")).andExpect(status().isPreconditionFailed());
        mvc.perform(write(M+"/ho-so/77/yeu-cau-bo-sung",REQUEST.replace("\"content\"","\"studentId\":\"502\",\"content\""),UUID.randomUUID().toString(),tag(),"staff")).andExpect(status().isBadRequest());
        mvc.perform(as(get(P+"/ho-so/77/bo-sung"),"sv")).andExpect(status().isBadRequest());
        mvc.perform(read(M+"/ho-so?size=51","staff")).andExpect(status().isBadRequest());
    }
    @Test void expiredRequestWithdrawnRecordAndCouncilLockRejectSupplement()throws Exception{
        String next=request();requests.getFirst().setDeadline(OffsetDateTime.parse("2026-12-24T00:00:00Z"));
        mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/100/nop",BODY,UUID.randomUUID().toString(),next,"sv")).andExpect(status().isConflict()).andExpect(jsonPath("code").value("SUPPLEMENT_EXPIRED"));
        root.setStatus("DA_RUT");mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/100/nop",BODY,UUID.randomUUID().toString(),next,"sv")).andExpect(status().isConflict()).andExpect(jsonPath("code").value("APPLICATION_STATE_CONFLICT"));
        root.setStatus("DA_NOP");doThrow(new HocBongFailure(409,"WITHDRAWAL_LOCKED")).when(notices).kiemTraDuocRut(1);
        mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/100/nop",BODY,UUID.randomUUID().toString(),next,"sv")).andExpect(status().isConflict()).andExpect(jsonPath("code").value("WITHDRAWAL_LOCKED"));
    }
    @Test void wrongRequestAndWrongFormAreRejectedBeforeWritingNewSubmission()throws Exception{
        String next=request();mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/101/nop",BODY,UUID.randomUUID().toString(),next,"sv")).andExpect(status().isNotFound());
        mvc.perform(write(P+"/ho-so/77/yeu-cau-bo-sung/100/nop",BODY.replace("\"2\"","\"3\""),UUID.randomUUID().toString(),next,"sv")).andExpect(status().isConflict()).andExpect(jsonPath("code").value("FORM_CHANGED"));assertThat(submissions).hasSize(1);
    }
}
