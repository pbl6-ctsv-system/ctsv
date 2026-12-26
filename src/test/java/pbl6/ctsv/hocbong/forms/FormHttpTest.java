package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.forms.entity.FormVersion;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

class FormHttpTest {
    final String base=FormController.BASE;
    final ObjectMapper json=new ObjectMapper();
    final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final FormRepository repo=mock(FormRepository.class);
    final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final Map<UUID,FormRepository.CommandRecord> commands=new HashMap<>();
    FormService service; MockMvc mvc; long revision=10;
    static final String FIELDS="[{\"code\":\"name\",\"label\":\"Họ tên\",\"type\":\"TEXT\",\"required\":true}]";
    String createBody="{\"kind\":\"TAI_TRO_HO_SO\",\"code\":\"hoso\",\"name\":\"Hồ sơ\",\"fields\":"+FIELDS+"}";
    @BeforeEach void setup() throws Exception {
        for (String token:List.of("tt","dh","kkht")) {
            var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);
            when(auth.verifyAccessToken(token)).thenReturn(p);
            when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(user(token),null,p));
        }
        when(tx.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i -> {
            long user=i.getArgument(0); String permission=i.getArgument(2);
            return (user==301 && permission.equals(Kind.TAI_TRO_HO_SO.permission) || user==302 && permission.equals(Kind.DU_HOC_THONG_BAO.permission))
                    ? FoundationAuthzPort.AuthorizationDecision.allow()
                    : FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);
        });
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        var tt=row(1,Kind.TAI_TRO_HO_SO,"NHAP"); var released=row(2,Kind.TAI_TRO_HO_SO,"PHAT_HANH"); var dh=row(3,Kind.DU_HOC_THONG_BAO,"NHAP");
        for (var row:List.of(tt,released,dh)) { when(repo.get(row.getId())).thenReturn(row); when(repo.locked(row.getId())).thenReturn(row); }
        when(repo.list(any(),anyInt(),anyInt())).thenReturn(List.of(tt)); when(repo.count(any())).thenReturn(1L);
        when(repo.nextNumber(anyString())).thenReturn(1);
        doAnswer(i -> { var row=i.getArgument(0,FormVersion.class); if(row.getId()==null)ReflectionTestUtils.setField(row,"id",10L);
            ReflectionTestUtils.setField(row,"rowVersion",ByteBuffer.allocate(8).putLong(++revision).array()); return null; }).when(repo).save(any());
        when(repo.receipt(anyLong(),any())).thenAnswer(i -> commands.get(i.getArgument(1,UUID.class)));
        doAnswer(i -> {var e=i.getArgument(0,NhatKyHocBongWriter.SuKien.class);commands.put(e.correlationId(),(FormRepository.CommandRecord)e.duLieuSau());return null;}).when(audit).ghi(any());
        service=new FormService(repo,json,authz,roles,audit,Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"),ZoneOffset.UTC));
        var access=new HocBongAccess(tx,identities,roles,authz);
        mvc=MockMvcBuilders.standaloneSetup(new FormController(auth,access,service,json)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    private static long user(String token){return switch(token){case "tt"->301;case "dh"->302;default->303;};}
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request,String token){
        return request.header("Authorization","Bearer "+token).accept(MEDIA)
                .with(r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(user(token),null,901L));return r;});
    }
    private MockHttpServletRequestBuilder command(MockHttpServletRequestBuilder request,String body,String key){return as(request,"tt").contentType("application/json").header("Idempotency-Key",key).content(body);}
    private FormVersion row(long id,Kind kind,String status)throws Exception{
        var row=new FormVersion();ReflectionTestUtils.setField(row,"id",id);ReflectionTestUtils.setField(row,"rowVersion",ByteBuffer.allocate(8).putLong(id).array());
        row.setKind(kind.name());row.setCode("form"+id);row.setName("Biểu mẫu");row.setNumber(1);row.setStatus(status);
        row.setCreatedAt(OffsetDateTime.parse("2026-12-24T00:00:00Z"));row.setUpdatedAt(row.getCreatedAt());
        if(status.equals("PHAT_HANH")){row.setReleaser(301L);row.setReleasedAt(row.getCreatedAt());}
        new FormCodec(json).apply(row,FormSchema.fields(json.readTree(FIELDS)));return row;
    }
    private String tag(long id){return "\"hbform_"+Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(8).putLong(id).array())+"\"";}
    @Test void canonicalAuthenticationStaffAndCapabilityAreRequired()throws Exception{
        mvc.perform(get(base).accept(MEDIA)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(base),"tt").with(r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(301,501L,null));return r;})).andExpect(status().isForbidden());
        mvc.perform(as(get(base),"kkht").param("kind","TAI_TRO_HO_SO")).andExpect(status().isForbidden());
        verifyNoInteractions(repo);
    }
    @Test void kindPermissionsAreIsolatedIncludingDirectIds()throws Exception{
        mvc.perform(as(get(base),"tt").param("kind","DU_HOC_THONG_BAO")).andExpect(status().isForbidden());
        mvc.perform(as(get(base+"/3"),"tt")).andExpect(status().isForbidden());
        mvc.perform(as(get(base+"/1"),"dh")).andExpect(status().isForbidden());
        mvc.perform(as(get(base+"/1"),"tt")).andExpect(status().isOk()).andExpect(header().string("ETag",tag(1))).andExpect(jsonPath("$.fields[0].rules.maxLength").value(500));
    }
    @Test void catalogueIsBoundedStrictAndNoStore()throws Exception{
        mvc.perform(as(get(base),"tt").param("kind","TAI_TRO_HO_SO")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(as(get(base),"tt").param("kind","TAI_TRO_HO_SO").param("size","51")).andExpect(status().isBadRequest());
        mvc.perform(as(get(base),"tt").param("kind","TAI_TRO_HO_SO","TAI_TRO_HO_SO")).andExpect(status().isBadRequest());
        mvc.perform(as(get(base),"tt").param("kind","TAI_TRO_HO_SO").param("extra","x")).andExpect(status().isBadRequest());
    }
    @Test void schemaMediaAndDuplicateJsonAreRejected()throws Exception{
        mvc.perform(as(get(base),"tt").accept("application/json").param("kind","TAI_TRO_HO_SO")).andExpect(status().isBadRequest());
        mvc.perform(command(post(base),createBody.replace("\"name\":\"Hồ sơ\"","\"name\":\"A\",\"name\":\"B\""),UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        mvc.perform(command(post(base),createBody.replace("\"TEXT\"","\"SCRIPT\""),UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        mvc.perform(as(post(base),"tt").contentType("text/plain").content(createBody)).andExpect(status().isUnsupportedMediaType());
        verify(repo,never()).save(any());
    }
    @Test void createsAuditsAndReplaysExactCommandButRejectsKeyReuse()throws Exception{
        String key=UUID.randomUUID().toString();
        String first=mvc.perform(command(post(base),createBody,key)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","false")).andExpect(jsonPath("$.id").value("10")).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(first).path("code").asText()).matches("bm_[0-9a-f]{32}");
        assertThat(json.readTree(first).path("fields").get(0).path("code").asText()).matches("f_[0-9a-f]{32}");
        mvc.perform(command(post(base),createBody,key)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","true")).andExpect(content().json(first));
        mvc.perform(command(post(base),createBody.replace("Hồ sơ","Khác"),key)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("KEY_REUSED"));
        verify(repo,times(1)).save(any()); verify(audit,times(1)).ghi(any());
    }
    @Test void commandLookupUsesActorAndKindAndDoesNotReplay()throws Exception{
        String key=UUID.randomUUID().toString();mvc.perform(command(post(base),createBody,key)).andExpect(status().isCreated());
        mvc.perform(as(get(base+"/lenh/"+key),"tt").param("kind","TAI_TRO_HO_SO")).andExpect(status().isOk()).andExpect(jsonPath("$.operation").value("create"));
        mvc.perform(as(get(base+"/lenh/"+key),"dh").param("kind","DU_HOC_THONG_BAO")).andExpect(status().isNotFound());
        verify(repo,times(1)).save(any());
    }
    @Test void editingRequiresIfMatchAndPublishedIsImmutable()throws Exception{
        String body="{\"name\":\"Sửa\",\"fields\":"+FIELDS+"}";
        mvc.perform(command(put(base+"/1"),body,UUID.randomUUID().toString())).andExpect(status().isPreconditionRequired());
        mvc.perform(command(put(base+"/1"),body,UUID.randomUUID().toString()).header("If-Match",tag(99))).andExpect(status().isPreconditionFailed());
        mvc.perform(command(put(base+"/2"),body,UUID.randomUUID().toString()).header("If-Match",tag(2))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FORM_IMMUTABLE"));
        verify(repo,never()).save(any());
    }
    @Test void releaseKeepsExactSchemaAndAuditsInTheWriterTransaction()throws Exception{
        String key=UUID.randomUUID().toString();
        mvc.perform(command(post(base+"/1/phat-hanh"),"{}",key).header("If-Match",tag(1))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PHAT_HANH"));
        mvc.perform(command(post(base+"/1/phat-hanh"),"{}",key).header("If-Match",tag(1))).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));
        verify(audit,times(1)).ghi(argThat(e->e.vaiTroId()==74 && e.hanhDong().equals("form.release")));
    }
    @Test void inheritsPublishedOnlyAndDoesNotOverwriteSource()throws Exception{
        when(repo.nextNumber("form2")).thenReturn(2);
        mvc.perform(command(post(base+"/2/ke-thua"),"{}",UUID.randomUUID().toString()).header("If-Match",tag(2))).andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.parentId").value("2")).andExpect(jsonPath("$.status").value("NHAP"));
        assertThat(repo.get(2).getStatus()).isEqualTo("PHAT_HANH");
        when(repo.hasDraft("form2")).thenReturn(true);
        mvc.perform(command(post(base+"/2/ke-thua"),"{}",UUID.randomUUID().toString()).header("If-Match",tag(2))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FORM_DRAFT_EXISTS"));
    }
    @Test void previewChecksUnsavedValuesWithoutWritingAnything()throws Exception{
        String body="{\"kind\":\"TAI_TRO_HO_SO\",\"fields\":"+FIELDS+",\"answers\":{}}";
        mvc.perform(as(post(base+"/xem-truoc"),"tt").contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false)).andExpect(jsonPath("$.issues[0].field").value("name"));
        verifyNoInteractions(repo,audit);
    }
    @Test void publicPortRejectsDraftAndWrongKindAndKeepsExactPublishedId()throws Exception{
        assertThatThrownBy(()->service.banPhatHanh(1,"TAI_TRO_HO_SO")).isInstanceOf(HocBongFailure.class);
        assertThatThrownBy(()->service.banPhatHanh(2,"DU_HOC_THONG_BAO")).isInstanceOf(HocBongFailure.class);
        assertThat(service.banPhatHanh(2,"TAI_TRO_HO_SO").id()).isEqualTo(2);
        assertThat(service.kiemTra(2,"TAI_TRO_HO_SO",json.readTree("{\"name\":\"SV\"}")).valid()).isTrue();
    }
    @Test void codecRefusesUnsupportedStoredSchemaRatherThanDroppingFields()throws Exception{
        var row=repo.get(1);row.setDefinition(row.getDefinition().replace("\"schemaVersion\":1","\"schemaVersion\":2"));
        assertThatThrownBy(()->service.get(1,new HocBongAccess.Actor(301,null,null))).isInstanceOf(HocBongFailure.class).extracting(e->((HocBongFailure)e).code()).isEqualTo("FORM_INTEGRITY_FAILED");
    }
    @Test void deleteDraftRequiresExactVersionAndReturnsDurableSnapshot()throws Exception{
        mvc.perform(command(delete(base+"/1"),"",UUID.randomUUID().toString()).header("If-Match",tag(1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("1")).andExpect(header().string("Idempotency-Replayed","false"));
    }
    @Test void deletedDraftCanReplayAndLookupWithoutReadingTheRemovedRow()throws Exception{
        String key=UUID.randomUUID().toString();
        var first=mvc.perform(command(delete(base+"/1"),"",key).header("If-Match",tag(1))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        when(repo.get(1)).thenThrow(new HocBongFailure(404,"NOT_FOUND"));
        mvc.perform(command(delete(base+"/1"),"",key).header("If-Match",tag(1))).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true")).andExpect(content().json(first));
        mvc.perform(as(get(base+"/lenh/"+key+"?kind=TAI_TRO_HO_SO"),"tt")).andExpect(status().isOk()).andExpect(jsonPath("$.operation").value("delete")).andExpect(jsonPath("$.detail.id").value("1"));
        verify(repo,times(1)).removeDraft(any());
        mvc.perform(command(delete(base+"/1"),"",key).header("If-Match",tag(9))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("KEY_REUSED"));
    }
    @Test void successfulUpdateCanReplayAfterTheDraftIsDeleted()throws Exception{
        String key=UUID.randomUUID().toString(),body="{\"name\":\"Tên mới\",\"fields\":"+FIELDS+"}";
        String first=mvc.perform(command(put(base+"/1"),body,key).header("If-Match",tag(1))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        when(repo.get(1)).thenThrow(new HocBongFailure(404,"NOT_FOUND"));
        mvc.perform(command(put(base+"/1"),body,key).header("If-Match",tag(1))).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true")).andExpect(content().json(first));
        verify(repo,times(1)).save(any());
    }
    @Test void deleteRejectsPublishedReferencedStaleAndMissingVersionDrafts()throws Exception{
        mvc.perform(command(delete(base+"/2"),"",UUID.randomUUID().toString()).header("If-Match",tag(2))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FORM_IMMUTABLE"));
        mvc.perform(command(delete(base+"/1"),"",UUID.randomUUID().toString())).andExpect(status().isPreconditionRequired());
        mvc.perform(command(delete(base+"/1"),"",UUID.randomUUID().toString()).header("If-Match",tag(9))).andExpect(status().isPreconditionFailed());
        when(repo.referenced(1)).thenReturn(true);
        mvc.perform(command(delete(base+"/1"),"",UUID.randomUUID().toString()).header("If-Match",tag(1))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FORM_IN_USE"));
        verify(repo,never()).removeDraft(any());verifyNoInteractions(audit);
    }
    @Test void deleteChecksKindPermissionAndRejectsUnexpectedBodyOrQuery()throws Exception{
        mvc.perform(as(delete(base+"/BAD"),"kkht")).andExpect(status().isForbidden());
        mvc.perform(as(delete(base+"/3"),"tt").header("If-Match",tag(3)).header("Idempotency-Key",UUID.randomUUID())).andExpect(status().isForbidden());
        mvc.perform(command(delete(base+"/1"),"{}",UUID.randomUUID().toString()).header("If-Match",tag(1))).andExpect(status().isBadRequest());
        mvc.perform(command(delete(base+"/1?extra=1"),"",UUID.randomUUID().toString()).header("If-Match",tag(1))).andExpect(status().isBadRequest());
        verify(repo,never()).removeDraft(any());
    }
    @Test void createsWithoutAnyUserSuppliedCodesAndReplayKeepsGeneratedCodes()throws Exception{
        String key=UUID.randomUUID().toString();
        String body="{\"kind\":\"TAI_TRO_HO_SO\",\"name\":\"Biểu mẫu tự động\",\"fields\":[{\"clientId\":\"draft_00000000000000000000000000000001\",\"label\":\"Họ tên\",\"type\":\"TEXT\",\"required\":true}]}";
        String first=mvc.perform(command(post(base),body,key)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var value=json.readTree(first);
        assertThat(value.path("code").asText()).matches("bm_[0-9a-f]{32}");
        assertThat(value.path("fields").get(0).path("code").asText()).matches("f_[0-9a-f]{32}");
        mvc.perform(command(post(base),body,key)).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","true")).andExpect(content().json(first));
        verify(repo,times(1)).save(any());
    }
    @Test void editingKeepsExistingFieldCodesAndAllocatesOnlyNewOnes()throws Exception{
        String body="{\"name\":\"Đổi tên\",\"fields\":[{\"code\":\"name\",\"label\":\"Họ và tên\",\"type\":\"TEXT\",\"required\":true},{\"clientId\":\"draft_00000000000000000000000000000002\",\"label\":\"Địa chỉ\",\"type\":\"TEXT\",\"required\":false}]}";
        var result=mvc.perform(command(put(base+"/1"),body,UUID.randomUUID().toString()).header("If-Match",tag(1))).andExpect(status().isOk()).andExpect(jsonPath("$.code").value("form1")).andExpect(jsonPath("$.fields[0].code").value("name")).andReturn();
        assertThat(json.readTree(result.getResponse().getContentAsString()).path("fields").get(1).path("code").asText()).matches("f_[0-9a-f]{32}");
    }
}
