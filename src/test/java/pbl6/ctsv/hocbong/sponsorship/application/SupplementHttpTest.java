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
import pbl6.ctsv.hocbong.sponsorship.review.*;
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
    final pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository ledger=mock(pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository.class);
    final StudentAcademicSource academicSource=mock(StudentAcademicSource.class);final SponsoredAcademicReader academicReader=new SponsoredAcademicReader(academicSource);
    final ReviewRepository reviewRepo=mock(ReviewRepository.class);ReviewService reviews;
    final Map<UUID,ReviewRepository.CommandRecord> reviewCommands=new HashMap<>();ReviewDtos.Precheck precheck;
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
        when(repo.latestProfiles(anyList())).thenAnswer(i->Map.of(root.getId(),submission.getProfile()));
        when(repo.latest(anyLong())).thenAnswer(i->submission);when(repo.attachments(anyLong())).thenReturn(links);
        when(repo.byNotice(anyLong(),anyLong())).thenAnswer(i->root!=null&&i.getArgument(0,Long.class)==1&&i.getArgument(1,Long.class)==501?Optional.of(root):Optional.empty());
        when(repo.list(anyLong(),anyInt(),anyInt())).thenAnswer(i->root==null?List.of():List.of(root));
        doAnswer(i->{Object row=i.getArgument(0);if(row instanceof SponsoredApplication r){root=r;ReflectionTestUtils.setField(r,"id",77L);ReflectionTestUtils.setField(r,"rowVersion",ByteBuffer.allocate(8).putLong(++version).array());}else if(row instanceof ApplicationSubmission s){submission=s;ReflectionTestUtils.setField(s,"id",87L+s.getNumber());submissions.add(s);}else if(row instanceof SupplementRequest r){if(r.getId()==null){ReflectionTestUtils.setField(r,"id",100L+requests.size());requests.add(r);}}else{links.add((ApplicationAttachment)row);ReflectionTestUtils.setField(row,"id",99L);}return null;}).when(repo).save(any());
        when(repo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?commands.get(i.getArgument(1,UUID.class)):null);
        doAnswer(i->{var e=i.getArgument(0,NhatKyHocBongWriter.SuKien.class);if(e.duLieuSau() instanceof ApplicationRepository.CommandRecord record)commands.put(e.correlationId(),record);else if(e.duLieuSau() instanceof ReviewRepository.CommandRecord record)reviewCommands.put(e.correlationId(),record);else supplementCommands.put(e.correlationId(),(SupplementRepository.CommandRecord)e.duLieuSau());return null;}).when(audit).ghi(any());
        service=new ApplicationService(repo,json,notices,forms,files,profiles,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"),ZoneOffset.UTC));
        when(authz.checkManagement(anyLong(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(75)));
        when(supplementRepo.list(any(),nullable(Long.class),anyInt(),anyInt())).thenAnswer(i->i.getArgument(1)==null||Long.valueOf(1).equals(i.getArgument(1))?List.of(root):List.of());
        when(supplementRepo.count(any(),nullable(Long.class))).thenAnswer(i->i.getArgument(1)==null||Long.valueOf(1).equals(i.getArgument(1))?1L:0L);
        when(notices.danhMucHoSo(anyInt(),anyInt(),nullable(String.class),any())).thenAnswer(i->new ThongBaoTaiTroAccess.DanhMucHoSo(List.of(new ThongBaoTaiTroAccess.LuaChonHoSo("1","HB ABC","2026-2027"),new ThongBaoTaiTroAccess.LuaChonHoSo("2","HB ABC","2025-2026")),i.getArgument(0),i.getArgument(1),2));
        when(supplementRepo.root(anyLong(),anyBoolean())).thenAnswer(i->{if(i.getArgument(0,Long.class)!=77)throw new pbl6.ctsv.hocbong.exception.HocBongFailure(404,"NOT_FOUND");return root;});
        when(supplementRepo.requests(77)).thenAnswer(i->requests.reversed());
        when(supplementRepo.submissions(77)).thenAnswer(i->submissions.reversed().stream().map(s->new SupplementDtos.SubmissionView(s.getId().toString(),s.getNumber(),s.getRequestId()==null?null:s.getRequestId().toString(),s.getSubmittedAt().toInstant().toString())).toList());
        when(supplementRepo.submission(eq(77L),anyInt())).thenAnswer(i->submissions.stream().filter(v->v.getNumber()==i.getArgument(1,Integer.class)).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND")));
        when(supplementRepo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?supplementCommands.get(i.getArgument(1,UUID.class)):null);
        supplements=new SupplementService(supplementRepo,repo,service,json,notices,forms,files,profiles,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T01:00:00Z"),ZoneOffset.UTC),academicReader);
        when(reviewRepo.progress(anyList())).thenReturn(Map.of("77",new ReviewDtos.Progress("77",1,"CHUA_SO_DUYET")));
        when(reviewRepo.stageCounts(any(),nullable(Long.class))).thenAnswer(i->{var counts=new LinkedHashMap<String,Long>();ReviewRules.STAGES.forEach(s->counts.put(s,0L));long total=i.getArgument(1)==null||Long.valueOf(1).equals(i.getArgument(1))?1:0;counts.put("CHUA_SO_DUYET",total);counts.put("ALL",total);return counts;});
        when(reviewRepo.precheck(77)).thenAnswer(i->precheck);
        when(reviewRepo.receipt(anyLong(),any())).thenAnswer(i->i.getArgument(0,Long.class)==301?reviewCommands.get(i.getArgument(1,UUID.class)):null);
        doAnswer(i->{precheck=new ReviewDtos.Precheck(1,i.getArgument(2),"301","2026-12-25T01:00:00Z");ReflectionTestUtils.setField(root,"rowVersion",ByteBuffer.allocate(8).putLong(++version).array());return null;}).when(reviewRepo).complete(anyLong(),anyInt(),any(),anyLong(),any());
        when(ledger.capture(anyString(),anyString(),anyLong(),any())).thenAnswer(i->new pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.Snapshot(i.getArgument(0),i.getArgument(1),"2026-12-25T01:00:00Z","0",List.of()));
        reviews=new ReviewService(reviewRepo,repo,supplementRepo,service,supplements,notices,roles,audit,json,Clock.fixed(Instant.parse("2026-12-25T01:00:00Z"),ZoneOffset.UTC),ledger,academicReader);
        mvc=MockMvcBuilders.standaloneSetup(new ApplicationController(auth,new HocBongAccess(tx,identities,roles,authz),service,json),new SupplementController(auth,new HocBongAccess(tx,identities,roles,authz),supplements,json),new ReviewController(auth,new HocBongAccess(tx,identities,roles,authz),reviews,json)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
        when(academicSource.read(anyList())).thenAnswer(i->i.getArgument(0,List.class).stream().map(v->{var q=(StudentAcademicSource.AtDate)v;return new StudentAcademicSource.Scores(q.reference(),q.date(),12L,"Học kỳ 1 năm học 2026-2027","2026-2027",new java.math.BigDecimal("8.25"),new java.math.BigDecimal("90"),"AVAILABLE");}).toList());
        when(notices.noiDungHoSo(1)).thenReturn(new ThongBaoTaiTroAccess.NoiDungHoSo("Nội dung học bổng","Điều kiện xét"));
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
    @Test void applicationContextIsReadOnlyAndOwned()throws Exception{
        mvc.perform(read(P+"/ho-so/77/doi-chieu","sv")).andExpect(status().isOk()).andExpect(jsonPath("academic.average").value("8.25")).andExpect(jsonPath("academic.conduct").value("90")).andExpect(jsonPath("academic.referenceDate").value("2026-12-25")).andExpect(jsonPath("notice.content").value("Nội dung học bổng"));
        mvc.perform(read(M+"/ho-so/77/doi-chieu","staff")).andExpect(status().isOk()).andExpect(jsonPath("notice.conditions").value("Điều kiện xét"));
        clearInvocations(academicSource,notices,audit);
        mvc.perform(read(P+"/ho-so/77/doi-chieu","other")).andExpect(status().isNotFound());
        verifyNoInteractions(academicSource,notices,audit);
        mvc.perform(read(M+"/ho-so/77/doi-chieu?studentId=501","staff")).andExpect(status().isBadRequest());
    }
    @Test void scoreSortingUsesWholeFilteredSetBeforeThePage()throws Exception{
        var all=List.of(SponsoredAcademicReader.request(77,501,root.getSubmittedAt()),SponsoredAcademicReader.request(78,502,root.getSubmittedAt()));
        when(reviewRepo.academicCandidates("ABC",1L,"CHUA_SO_DUYET")).thenReturn(all);
        when(academicSource.pageByScore(all,StudentAcademicSource.Metric.AVERAGE,StudentAcademicSource.Direction.DESC,0,1)).thenReturn(List.of(new StudentAcademicSource.Scores(77,all.getFirst().date(),12L,"Kỳ 1",null,new java.math.BigDecimal("9.5"),new java.math.BigDecimal("90"),"AVAILABLE")));
        when(reviewRepo.academicPage(List.of(77L))).thenReturn(List.of(root));
        mvc.perform(review(get(ReviewController.M+"?q=ABC&noticeId=1&stage=CHUA_SO_DUYET&sortBy=average&sortDirection=desc&page=0&size=1"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value(2)).andExpect(jsonPath("items[0].application.id").value("77")).andExpect(jsonPath("items[0].academic.average").value("9.5"));
        verify(academicSource).pageByScore(all,StudentAcademicSource.Metric.AVERAGE,StudentAcademicSource.Direction.DESC,0,1);
        verify(reviewRepo,never()).select(any(),any(),any(),anyInt(),anyInt());
    }
    @Test void scoreSortRejectsUnknownFieldsAndRequiresExistingManagementPermission()throws Exception{
        for(String query:List.of("sortBy=profile&sortDirection=desc","sortDirection=asc","sortBy=average","sortBy=average&sortDirection=sideways"))mvc.perform(review(get(ReviewController.M+"?"+query),"staff")).andExpect(status().isBadRequest());
        clearInvocations(academicSource);
        when(authz.checkManagement(anyLong(),any(),eq("hocbong.taitro.record.manage"))).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(review(get(ReviewController.M+"?sortBy=average&sortDirection=desc"),"staff")).andExpect(status().isForbidden());
        verifyNoInteractions(academicSource);
    }
    @Test void academicAmbiguityDoesNotRewriteOrBlockTheApplication()throws Exception{
        String before=tag();String profile=submission.getProfile(),basis=submission.getBasis();
        when(academicSource.read(anyList())).thenReturn(List.of(new StudentAcademicSource.Scores(77,LocalDate.of(2026,12,25),null,null,null,null,null,"SEMESTER_AMBIGUOUS")));
        mvc.perform(read(M+"/ho-so/77/doi-chieu","staff")).andExpect(status().isOk()).andExpect(jsonPath("academic.status").value("SEMESTER_AMBIGUOUS")).andExpect(jsonPath("academic.average").doesNotExist());
        assertThat(tag()).isEqualTo(before);assertThat(submission.getProfile()).isEqualTo(profile);assertThat(submission.getBasis()).isEqualTo(basis);
    }
    @Test void reviewWorkspaceIsAvailableToRecordManager()throws Exception{
        mvc.perform(as(get(M+"/so-duyet/77"),"staff").with(r->{r.removeHeader("Accept");r.addHeader("Accept","application/vnd.ctsv.hocbong.sponsored-review-1+json");return r;})).andExpect(status().isOk());
    }
    private MockHttpServletRequestBuilder review(MockHttpServletRequestBuilder request,String token){return as(request,token).with(r->{r.removeHeader("Accept");r.addHeader("Accept",ReviewDtos.MEDIA);return r;});}
    @Test void reviewPrivacyAndManagementPermissionAreChecked()throws Exception{
        mvc.perform(review(get(ReviewController.P+"/77"),"sv")).andExpect(status().isOk()).andExpect(jsonPath("appointments").isArray()).andExpect(jsonPath("candidates").doesNotExist()).andExpect(jsonPath("precheck").doesNotExist());
        mvc.perform(review(get(ReviewController.P+"/77"),"other")).andExpect(status().isNotFound());
        mvc.perform(review(get(ReviewController.M+"/77"),"sv")).andExpect(status().isForbidden());
        when(authz.checkManagement(anyLong(),any(),eq("hocbong.taitro.record.manage"))).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(review(get(ReviewController.M+"/77"),"staff")).andExpect(status().isForbidden());
    }
    @Test void reviewCompleteRequiresCasStrictBodyAndReplaysOriginalReceipt()throws Exception{
        String path=ReviewController.M+"/77/du-ho-so",body="{\"submissionNumber\":1,\"note\":\"Đủ hồ sơ\"}",key=UUID.randomUUID().toString(),old=tag();
        mvc.perform(review(post(path),"staff").contentType("application/json").header("Idempotency-Key",key).content(body)).andExpect(status().isPreconditionRequired());
        mvc.perform(review(post(path),"staff").contentType("application/json").header("Idempotency-Key",key).header("If-Match",old).content(body.replace("1,","1,\"unexpected\":true,"))).andExpect(status().isBadRequest());
        mvc.perform(review(post(path),"staff").contentType("application/json").header("Idempotency-Key",key).header("If-Match",old).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("precheck.submissionNumber").value(1)).andExpect(header().string("Idempotency-Replayed","false"));
        root.setStatus("DA_RUT");
        mvc.perform(review(post(path),"staff").contentType("application/json").header("Idempotency-Key",key).header("If-Match",old).content(body)).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));
        mvc.perform(review(get(ReviewController.M+"/lenh/"+key),"staff")).andExpect(status().isOk()).andExpect(jsonPath("operation").value("complete"));
        verify(reviewRepo,times(1)).complete(anyLong(),anyInt(),any(),anyLong(),any());
    }
    @Test void reviewListPreservesScholarshipFilterAndRejectsUnsupportedAccept()throws Exception{
        mvc.perform(review(get(ReviewController.M+"?noticeId=1&q=&page=0&size=20"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("items[0].review.stage").value("CHUA_SO_DUYET")).andExpect(jsonPath("totalElements").value(1));
        mvc.perform(review(get(ReviewController.M+"?noticeId=2"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value(0));
        mvc.perform(review(get(ReviewController.M+"?extra=1"),"staff")).andExpect(status().isBadRequest());
        mvc.perform(as(get(ReviewController.M+"/77"),"staff")).andExpect(status().isBadRequest());
    }
    @Test void reviewInboxCountsMatchScholarshipSearchAndIncludeAllStages()throws Exception{
        mvc.perform(review(get(ReviewController.M+"?noticeId=1&q=&page=0&size=20"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("stageCounts.ALL").value(1)).andExpect(jsonPath("stageCounts.CHUA_SO_DUYET").value(1)).andExpect(jsonPath("stageCounts.CAN_BO_SUNG").value(0));
        mvc.perform(review(get(ReviewController.M+"?noticeId=2&q=&page=0&size=20"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("stageCounts.ALL").value(0));
    }
    @Test void overviewAllowsIndependentYearAndNoticeFiltersWithoutExposingApplications()throws Exception{
        var counts=new LinkedHashMap<String,Long>();counts.put("ALL",0L);ReviewRules.STAGES.forEach(s->counts.put(s,0L));
        for(String year:new String[]{null,"2026-2027"})for(Long notice:new Long[]{null,1L}){
            when(reviewRepo.overview(notice,year)).thenReturn(new ReviewDtos.Overview(notice==null?null:notice.toString(),year,counts,List.of()));
            var request=get(ReviewController.M+"/tong-quan");if(year!=null)request.param("academicYear",year);if(notice!=null)request.param("noticeId",notice.toString());
            mvc.perform(review(request,"staff")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("stageCounts.ALL").value(0)).andExpect(jsonPath("items").doesNotExist());
            verify(reviewRepo).overview(notice,year);
        }
    }
    @Test void overviewRejectsInvalidQueriesAndChecksPermissionBeforeParsing()throws Exception{
        clearInvocations(reviewRepo);
        for(String query:List.of("academicYear=2026-2028","academicYear=","noticeId=01","noticeId=1&noticeId=2","q=abc"))mvc.perform(review(get(ReviewController.M+"/tong-quan?"+query),"staff")).andExpect(status().isBadRequest());
        mvc.perform(review(get(ReviewController.M+"/tong-quan?academicYear=bad"),"sv")).andExpect(status().isForbidden());
        verify(reviewRepo,never()).overview(any(),any());
    }
    @Test void currentAnnualLedgerStartsEmptyAndRequiresManagementPermission()throws Exception{
        mvc.perform(review(get(ReviewController.M+"/77/tong-nam"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("total").value("0")).andExpect(jsonPath("academicYear").value("2026-2027")).andExpect(jsonPath("entries").isArray()).andExpect(header().string("ETag",tag())).andExpect(header().string("Cache-Control","no-store"));
        for(String query:List.of("studentId=502","academicYear=2025-2026","q=other","stage=DA_RUT","noticeId=1&noticeId=2"))mvc.perform(review(get(ReviewController.M+"/77/tong-nam?"+query),"staff")).andExpect(status().isBadRequest());
        mvc.perform(review(get(ReviewController.M+"/78/tong-nam"),"staff")).andExpect(status().isNotFound());
        verify(ledger).capture(eq(root.getStudentCode()),eq("2026-2027"),eq(77L),any());
        mvc.perform(review(get(ReviewController.M+"/77/tong-nam"),"sv")).andExpect(status().isForbidden());
    }
    @Test void ledgerBookIsReadOnlyBoundedAndManagementOnly()throws Exception{
        when(ledger.book(eq("10223001"),eq("2026-2027"),isNull(),eq(0),eq(20),any())).thenReturn(new pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerDtos.BookPage(List.of(),0,20,0,"2026-12-25T01:00:00Z"));
        mvc.perform(review(get(ReviewController.M+"/so-da-nhan?q=10223001&academicYear=2026-2027&page=0&size=20"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value(0)).andExpect(header().string("Cache-Control","no-store"));
        for(String query:List.of("academicYear=2026","academicYear=2026-2028","academicYear=0000-0001","size=51","page=-1","studentId=501","academicYear=2026-2027&academicYear=2025-2026"))mvc.perform(review(get(ReviewController.M+"/so-da-nhan?"+query),"staff")).andExpect(status().isBadRequest());
        mvc.perform(review(get(ReviewController.M+"/so-da-nhan"),"sv")).andExpect(status().isForbidden());
    }
    @Test void reviewInboxFiltersStageBeforePaginationAndRejectsInvalidStages()throws Exception{
        when(reviewRepo.select("",1L,"CHUA_SO_DUYET",0,20)).thenReturn(List.of(root));
        mvc.perform(review(get(ReviewController.M+"?noticeId=1&q=&stage=CHUA_SO_DUYET&page=0&size=20"),"staff")).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value(1)).andExpect(jsonPath("items[0].review.stage").value("CHUA_SO_DUYET"));
        verify(reviewRepo).select("",1L,"CHUA_SO_DUYET",0,20);
        verify(repo).latestProfiles(List.of(root.getId()));
        for(String query:List.of("stage=","stage=ALL","stage=unknown","stage=DA_RUT&stage=CHUA_SO_DUYET","stage=CHUA_SO_DUYET&extra=1"))mvc.perform(review(get(ReviewController.M+"?"+query),"staff")).andExpect(status().isBadRequest());
        mvc.perform(review(get(ReviewController.M+"?stage=CHUA_SO_DUYET"),"sv")).andExpect(status().isForbidden());
    }
    @Test void managementListAcceptsOptionalScholarshipFilter()throws Exception{
        mvc.perform(read(M+"/ho-so?noticeId=1&q=&page=0&size=20","staff")).andExpect(status().isOk()).andExpect(jsonPath("items[0].application.id").value("77")).andExpect(jsonPath("totalElements").value(1));
        mvc.perform(read(M+"/ho-so?noticeId=2&q=&page=0&size=20","staff")).andExpect(status().isOk()).andExpect(jsonPath("items").isEmpty()).andExpect(jsonPath("totalElements").value(0));
        mvc.perform(read(M+"/ho-so?q=&page=0&size=20","staff")).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value(1));
    }
    @Test void managementScholarshipCatalogueUsesRecordPermissionAndBoundedPages()throws Exception{
        mvc.perform(read(M+"/ho-so/danh-muc-hoc-bong?page=0&size=50","staff")).andExpect(status().isOk()).andExpect(content().contentType(SM)).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("items[0].id").value("1")).andExpect(jsonPath("items[1].academicYear").value("2025-2026")).andExpect(jsonPath("totalElements").value(2));
        mvc.perform(read(M+"/ho-so/danh-muc-hoc-bong?size=51","staff")).andExpect(status().isBadRequest());
        mvc.perform(read(M+"/ho-so/danh-muc-hoc-bong","sv")).andExpect(status().isForbidden());
        when(authz.checkManagement(anyLong(),any(),eq(SupplementDtos.MANAGE))).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(read(M+"/ho-so/danh-muc-hoc-bong","staff")).andExpect(status().isForbidden());
        mvc.perform(read(M+"/ho-so","staff")).andExpect(status().isForbidden());
    }
    @Test void managementFilterRejectsInvalidDuplicateOrUnknownQueryParameters()throws Exception{
        for(String q:List.of("noticeId=0","noticeId=-1","noticeId=abc","noticeId=","noticeId=1&noticeId=2","noticeId=9223372036854775808","noticeId=1&extra=yes"))mvc.perform(read(M+"/ho-so?"+q,"staff")).andExpect(status().isBadRequest());
    }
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
