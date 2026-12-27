package pbl6.ctsv.hocbong.kkht.kiemtra;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.controller.KiemTraController;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.*;
import pbl6.ctsv.hocbong.web.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real parser/controller/Access, identity/grants/business/TM explicitly STUB. */
class KiemTraHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identity=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final KiemTraService service=mock(KiemTraService.class);
    final KiemTraPdfService pdf=mock(KiemTraPdfService.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final String base="/api/ctsv/hoc-bong/quan-ly/kkht",key="b1234567-1234-4234-8234-123456789012";
    final String submit="{\"revisionId\":\"3\",\"documentId\":\"4\",\"documentVersionId\":\"5\",\"documentSha256\":\""+"a".repeat(64)+"\",\"documentEtag\":\"\\\"document\\\"\"}";
    MockMvc mvc;
    static long user(String token) { return switch(token){case "cv"->11;case "pp"->12;case "dual"->13;case "pht"->14;case "admin"->15;default->16;}; }
    @BeforeEach void setup() {
        for(String token:List.of("cv","pp","dual","pht","admin","sv")) {
            var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);
            when(identity.identify(p,false)).thenReturn(new FoundationAccess.Identity(user(token),null,p));
        }
        when(tx.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        when(roles.findActiveGlobalRole(11,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(77)));
        for(long id:List.of(12L,13L))when(roles.findActiveGlobalRole(id,"HOC_BONG","pho_truong_phong")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(78)));
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i -> {
            long id=i.getArgument(0);String permission=i.getArgument(2);
            boolean allowed=id==11&&QuyenHocBong.DECISION.equals(permission)||(id==12||id==13)&&QuyenHocBong.CONFIRM.equals(permission);
            return allowed?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);
        });
        var access=new HocBongAccess(tx,identity,roles,authz);
        mvc=MockMvcBuilders.standaloneSetup(new KiemTraController(auth,access,service,pdf,new ObjectMapper()))
                .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors())
                .addFilters((jakarta.servlet.Filter)(request,response,chain) -> {
                    var r=(jakarta.servlet.http.HttpServletRequest)request;String h=r.getHeader("Authorization");
                    if(h!=null&&r.getRequestURI().contains("/quan-ly/"))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(user(h.substring(7)),null,901L));
                    chain.doFilter(request,response);
                }).build();
    }
    static Stream<Arguments> deniedCommands() {
        return Stream.of("/api/ctsv/hoc-bong/kkht","/api/ctsv/hoc-bong/quan-ly/kkht").flatMap(p ->
                Stream.of("/kiem-tra/BAD/xac-nhan","/kiem-tra/BAD/yeu-cau-sua","/dot-xet/BAD/lan-xet/BAD/hoi-dong/kiem-tra").flatMap(s ->
                        Stream.of("","sv","pht","admin",s.startsWith("/kiem-tra")?"cv":"pp").map(token -> Arguments.of(p+s,token,token.isEmpty()?401:403))));
    }
    @ParameterizedTest @MethodSource("deniedCommands")
    void authorizationPrecedesMalformedIdsAndBody(String path,String token,int status) throws Exception {
        var request=post(path).contentType("application/json").content("{bad");if(!token.isEmpty())request.header("Authorization","Bearer "+token);
        mvc.perform(request).andExpect(status().is(status));verifyNoInteractions(service,pdf);
    }
    View view(String state) {
        return new View(new ChiTiet(new Vong("8","1","2","3","4","5",state,"11","2026-12-13T00:00:00Z",state.equals("submitted")?null:"12",null,null,null),null,null,new HieuLuc(0,0,"0")),"\"review-tag\"");
    }
    @Test void cvSubmitsTypedExactReferencesWithWorkflowTagAndDurableKey() throws Exception {
        when(service.gui(eq(1L),eq(2L),any(),eq(UUID.fromString(key)),eq("\"context\""),any())).thenReturn(new DaGui(view("submitted"),false));
        mvc.perform(post(base+"/dot-xet/1/lan-xet/2/hoi-dong/kiem-tra").header("Authorization","Bearer cv").header("Idempotency-Key",key).header("If-Match","\"context\"").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content(submit))
                .andExpect(status().isCreated()).andExpect(header().string("ETag","\"review-tag\"")).andExpect(jsonPath("$.review.state").value("submitted"));
        verify(service).gui(eq(1L),eq(2L),argThat(c -> c.revisionId()==3&&c.documentVersionId()==5),any(),any(),argThat(a -> a.userId()==11));
    }
    @ParameterizedTest @ValueSource(strings={"pp","dual"})
    void ppWithOrWithoutPhtMayConfirmButNeedsNoGlobalReadPermission(String token) throws Exception {
        when(service.doc(eq(8L),any())).thenReturn(view("submitted"));
        mvc.perform(get(base+"/kiem-tra/8").header("Authorization","Bearer "+token).accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isOk());
        when(service.ketLuan(eq(8L),eq("confirmed"),isNull(),any(),any(),any())).thenReturn(new DaGui(view("confirmed"),false));
        mvc.perform(post(base+"/kiem-tra/8/xac-nhan").header("Authorization","Bearer "+token).header("Idempotency-Key",key).header("If-Match","\"review-tag\"").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.review.state").value("confirmed"));
        verify(service).ketLuan(eq(8L),eq("confirmed"),isNull(),any(),any(),argThat(a -> a.roleId()==78));
    }
    @Test void strictBodyAndQueryProtectFromStateAndActorOverrides() throws Exception {
        for(String value:List.of("{}","[]",submit+" {}",submit.replace("\"revisionId\":\"3\"","\"reviewerId\":\"12\",\"revisionId\":\"3\""))) {
            mvc.perform(post(base+"/dot-xet/1/lan-xet/2/hoi-dong/kiem-tra").header("Authorization","Bearer cv").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content(value)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(base+"/kiem-tra").param("size","101").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        mvc.perform(post(base+"/kiem-tra/8/yeu-cau-sua").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content("{\"reason\":\" \"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(service,pdf);
    }
    @Test void ppCannotUseConfirmationKeyToInjectAnActorOrMoney() throws Exception {
        mvc.perform(post(base+"/kiem-tra/8/xac-nhan").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content("{\"finalAmount\":\"0\",\"actorId\":\"11\"}"))
                .andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void ppReadsLabelsButCommandsKeepExistingWireAndEtag() throws Exception {
        var before=view("submitted");var v=before.body().review();
        var labeled=new Vong(v.id(),v.roundId(),v.runId(),v.revisionId(),v.documentId(),v.documentVersionId(),v.state(),v.submittedBy(),v.submittedAt(),v.reviewedBy(),v.reviewedAt(),v.reason(),new NhanHoSo("2025/2026 - Học kỳ 1 - Đợt 2",2,3));
        when(service.doc(eq(8L),any())).thenReturn(new View(new ChiTiet(labeled,null,null,new HieuLuc(0,0,"0")),before.etag()));
        mvc.perform(get(base+"/kiem-tra/8").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isOk()).andExpect(header().string("ETag",before.etag())).andExpect(jsonPath("$.review.display.runNumber").value(3)).andExpect(jsonPath("$.review.display.roundName").value("2025/2026 - Học kỳ 1 - Đợt 2"));
        when(service.gui(eq(1L),eq(2L),any(),any(),any(),any())).thenReturn(new DaGui(before,false));
        mvc.perform(post(base+"/dot-xet/1/lan-xet/2/hoi-dong/kiem-tra").header("Authorization","Bearer cv").header("Idempotency-Key",key).header("If-Match","\"context\"").accept(KiemTraDtos.MEDIA_TYPE).contentType("application/json").content(submit)).andExpect(status().isCreated()).andExpect(jsonPath("$.review.display").doesNotExist());
    }
    @ParameterizedTest @ValueSource(strings={"cv","pp"})
    void latestAndHistoryReadsUseReviewPermissionWithoutGlobalRoundRead(String token) throws Exception {
        var row=view("submitted").body().review();
        when(service.danhSachMoiNhat(any(),eq("submitted"),isNull(),any())).thenReturn(new Trang(List.of(row),0,20,1));
        mvc.perform(get(base+"/kiem-tra/moi-nhat").param("state","submitted").header("Authorization","Bearer "+token).accept(KiemTraDtos.MEDIA_TYPE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].id").value("8"));
        when(service.lichSu(eq(8L),any(),any())).thenReturn(new LichSu("1","2","8",List.of(row),0,20,1));
        mvc.perform(get(base+"/kiem-tra/8/lich-su").header("Authorization","Bearer "+token).accept(KiemTraDtos.MEDIA_TYPE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latestReviewId").value("8")).andExpect(jsonPath("$.roundId").value("1"));
        verify(service).danhSachMoiNhat(argThat(p->p[0]==0&&p[1]==20),eq("submitted"),isNull(),argThat(a->a.userId()==user(token)));
        verify(service).lichSu(eq(8L),argThat(p->p[0]==0&&p[1]==20),argThat(a->a.userId()==user(token)));
    }
    @Test void latestAndHistoryReadsKeepStrictQueriesAndDenyBeforeParse() throws Exception {
        for(String path:List.of("/kiem-tra/moi-nhat","/kiem-tra/BAD/lich-su")){
            for(String token:List.of("sv","pht","admin")){
                mvc.perform(get(base+path).param("unknown","1").header("Authorization","Bearer "+token).accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isForbidden());
            }
        }
        mvc.perform(get(base+"/kiem-tra/moi-nhat").param("state","draft").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra/8/lich-su").param("state","submitted").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra/8/lich-su").param("size","101").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        verifyNoInteractions(service,pdf);
    }
    @Test void latestAcceptsCanonicalYearAndRejectsInvalidOrRepeatedYears() throws Exception {
        when(service.danhSachMoiNhat(any(),isNull(),eq("2025-2026"),any())).thenReturn(new Trang(List.of(),1,20,0));
        mvc.perform(get(base+"/kiem-tra/moi-nhat").param("academicYear","2025-2026").param("page","1").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE))
            .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(1));
        verify(service).danhSachMoiNhat(argThat(p->p[0]==1&&p[1]==20),isNull(),eq("2025-2026"),any());
        clearInvocations(service);
        for(String year:List.of("","2025/2026","2025-2027","0000-0001"))
            mvc.perform(get(base+"/kiem-tra/moi-nhat").param("academicYear",year).header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra/moi-nhat").param("academicYear","2025-2026","2024-2025").header("Authorization","Bearer pp").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra/moi-nhat").param("academicYear","bad").header("Authorization","Bearer sv").accept(KiemTraDtos.MEDIA_TYPE)).andExpect(status().isForbidden());
        verifyNoInteractions(service,pdf);
    }
}
