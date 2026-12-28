package pbl6.ctsv.hocbong.kkht.thongke;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

class ThongKeHttpTest {
    final String base="/api/ctsv/hoc-bong/kkht/thong-ke";
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);final ThongKeService service=mock(ThongKeService.class);MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(tx.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        var access=new HocBongAccess(tx,identities,roles,HocBongAuthzFixture.fromMockedGrant(roles));
        mvc=MockMvcBuilders.standaloneSetup(new ThongKeController(auth,access,service,new ThongKeExcel())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void noAuthenticationAndNoReadPermissionNeverReachStatistics()throws Exception{
        mvc.perform(get(base).accept(MEDIA)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).header("Authorization","Bearer sv").accept(MEDIA).param("academicYear","bad")).andExpect(status().isForbidden());verifyNoInteractions(service);
    }
    @Test void catalogueUsesExplicitMediaNoStoreAndOptionalYear()throws Exception{
        when(service.catalogue(null)).thenReturn(new Catalogue(List.of("2025-2026"),"2025-2026",List.of()));
        mvc.perform(get(base+"/danh-muc").header("Authorization","Bearer cv").accept(MEDIA)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(jsonPath("$.academicYear").value("2025-2026"));
        var def=ArgumentCaptor.forClass(TransactionDefinition.class);verify(tx).getTransaction(def.capture());assertThat(def.getValue().isReadOnly()).isTrue();assertThat(def.getValue().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_SERIALIZABLE);assertThat(def.getValue().getTimeout()).isEqualTo(15);
    }
    @Test void pageBindsFiltersAndRejectsMalformedPaginationBeforeQueries()throws Exception{
        var path=base+"/trang";
        for(var bad:java.util.List.of("-1","50001","1.0","00")){
            mvc.perform(get(path).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("page",bad))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(get(path).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("sort","x").param("direction","asc")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
        mvc.perform(get(path).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("page","2").param("sort","remaining").param("direction","desc").param("revision","a".repeat(43))).andExpect(status().isOk());
        verify(service).page(new Filters("2025-2026",null,null,null,null,null,null),2,new ThongKeExcel.Order("remaining","desc"),"a".repeat(43));
    }
    @Test void reportKeepsBigintIdsAsCanonicalStringsAndBindsAllFilters()throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("semesterId","9007199254740993").param("roundId","8").param("cohortId","9").param("facultyId","10").param("groupId","11").param("programmeId","12")).andExpect(status().isOk());
        verify(service).report(new Filters("2025-2026","9007199254740993","8","9","10","11","12"));
    }
    @ParameterizedTest @ValueSource(strings={"2025/2026","2025-2027","2025-2026x","1999-2000","2025-2026\n"})
    void malformedYearIsRejected(String year)throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear",year)).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void badQueryDuplicatesGetBodyAndWrongMediaAreRejected()throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("nationalMajorId","1")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026","2025-2026")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept("application/json")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026").param("groupId","01")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void canonicalManagementEntryRequiresTrustedStaffBinding()throws Exception{
        String path="/api/ctsv/hoc-bong/quan-ly/kkht/thong-ke/danh-muc";
        mvc.perform(get(path).with(r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(301,901L,null));return r;}).header("Authorization","Bearer cv").accept(MEDIA)).andExpect(status().isForbidden());verifyNoInteractions(service);
        when(service.catalogue(null)).thenReturn(new Catalogue(List.of(),null,List.of()));
        mvc.perform(get(path).with(r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(301,null,901L));return r;}).header("Authorization","Bearer cv").accept(MEDIA)).andExpect(status().isOk());verify(service).catalogue(null);
    }
    @Test void excelUsesSameFiltersReadOnlyTransactionAndDownloadHeaders()throws Exception{
        var q=new Filters("2025-2026","21",null,null,null,null,"61");when(service.report(q)).thenReturn(ThongKeExcelTest.report());
        var result=mvc.perform(get(base+"/chi-tiet.xlsx").header("Authorization","Bearer cv").accept(ThongKeExcel.MEDIA).param("academicYear","2025-2026").param("semesterId","21").param("programmeId","61").param("sort","remaining").param("direction","asc"))
            .andExpect(status().isOk()).andExpect(content().contentType(ThongKeExcel.MEDIA)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString("ThongKe_KKHT_2025-2026.xlsx"))).andReturn();
        assertThat(result.getResponse().getContentAsByteArray()).startsWith((byte)'P',(byte)'K');verify(service).report(q);verify(auth,times(2)).requireCtsvAccess(any(),any());
        var definitions=ArgumentCaptor.forClass(TransactionDefinition.class);verify(tx,times(2)).getTransaction(definitions.capture());assertThat(definitions.getAllValues().getFirst().isReadOnly()).isTrue();assertThat(definitions.getAllValues().getFirst().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_SERIALIZABLE);assertThat(definitions.getAllValues().getLast().getTimeout()).isEqualTo(2);
    }
    @Test void excelRejectsUnauthorizedBadMediaSortAndDuplicateFiltersBeforeReading()throws Exception{
        String path=base+"/chi-tiet.xlsx";
        mvc.perform(get(path).accept(ThongKeExcel.MEDIA)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization","Bearer sv").accept(ThongKeExcel.MEDIA)).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization","Bearer cv").accept(MEDIA).param("academicYear","2025-2026")).andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization","Bearer cv").accept(ThongKeExcel.MEDIA).param("academicYear","2025-2026").param("sort","bad").param("direction","asc")).andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization","Bearer cv").accept(ThongKeExcel.MEDIA).param("academicYear","2025-2026","2025-2026")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void permissionRevocationDuringWorkbookRenderingReturnsNoWorkbook()throws Exception{
        when(service.report(any())).thenReturn(ThongKeExcelTest.report());doThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(403,"FORBIDDEN")).when(auth).requireCtsvAccess(any(),any());
        mvc.perform(get(base+"/chi-tiet.xlsx").header("Authorization","Bearer cv").accept(ThongKeExcel.MEDIA).param("academicYear","2025-2026")).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Content-Disposition"));
    }
}
