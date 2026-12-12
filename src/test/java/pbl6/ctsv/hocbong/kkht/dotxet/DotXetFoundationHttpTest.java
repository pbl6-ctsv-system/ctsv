package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual dispatch/parser/access/JSON; service/Auth/Foundation/TM doubles. No SQL/HTTP REAL claim. */
class DotXetFoundationHttpTest {
    @Test void listStillPassesSemesterAndPagingWithoutANumberFilter()throws Exception{
        when(canonical.danhSach(eq(21L),any())).thenReturn(new DotXetFoundationDtos.Page(List.of(),2,10,0));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId","21").param("page","2").param("size","10"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(10));
        verify(canonical).danhSach(eq(21L),argThat(p->Arrays.equals(p,new int[]{2,10})));
    }
    @Test void removedRoundNumberFilterIsRejectedBeforeTheListService()throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId","21").param("number","1"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(base).header("Authorization","Bearer sv").accept(media).param("semesterId","21").param("number","1"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(canonical);
    }
    @Test void groupedRepresentationNeverFallsBackToLegacyReaderWhenItsHandlerIsUnavailable()throws Exception{
        when(old.detail(1001L)).thenThrow(new IllegalStateException("Grouped requests must not reach the legacy reader"));
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv")
                .accept("application/vnd.ctsv.hocbong.groups-1+json"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));
        verifyNoInteractions(old,canonical,scope);
    }
    final String base="/api/ctsv/hoc-bong/kkht/dot-xet",media=DotXetFoundationDtos.MEDIA_TYPE;
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final DotXetFoundationService canonical=mock(DotXetFoundationService.class);final PhamViFoundationService scope=mock(PhamViFoundationService.class);
    final TruyVanDotXetService old=mock(TruyVanDotXetService.class);final DauVaoDotXetService oldWriter=mock(DauVaoDotXetService.class);
    final UUID key=UUID.fromString("a1234567-1234-4234-8234-123456789012");MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv")){var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(principal);when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,principal));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());var access=new HocBongAccess(tx,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));var json=new ObjectMapper();
        var handler=new DotXetFoundationHttp(auth,access,canonical,scope,json);
        @SuppressWarnings("unchecked") ObjectProvider<DotXetFoundationHttp> provider=mock(ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(handler);
        mvc=MockMvcBuilders.standaloneSetup(new DotXetController(auth,access,old,mock(HocKyService.class),json,oldWriter,mock(PhamViService.class),provider,null)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    DotXetFoundationDtos.View view(){return new DotXetFoundationDtos.View(new DotXetFoundationDtos.DotXet("1001","FOUNDATION",new HocKyHeThongDtos.HocKy("21","2610","SYN","2026-2027",1,"2026-09-01",null,true,null),1,"SYN","draft","301","3",false,"KHONG_LOC",1,new DotXetFoundationDtos.PhamVi(4,"9",1,"all","A".repeat(43),null,List.of(new DotXetFoundationDtos.Nhom("1","SYN","SYN","2","SYN","SYN","CN","21","2610",null)))),"\"canonical-tag\"");}
    String body(){return "{\"semesterId\":\"21\",\"catalogRevision\":\""+"A".repeat(43)+"\",\"scope\":{\"mode\":\"all\"},\"ruleVersionId\":\"3\",\"applyGraduationEligibility\":false,\"programTypeFilter\":\"KHONG_LOC\"}";}
    @Test void missingAndWildcardAcceptStayLegacy()throws Exception{
        when(old.list(isNull(),isNull(),any())).thenReturn(new DotXetDtos.Page<>(List.of(),0,20,0));
        mvc.perform(get(base).header("Authorization","Bearer cv")).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_JSON));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept("*/*")).andExpect(status().isOk());verifyNoInteractions(canonical,scope);
    }
    @Test void explicitReadUsesCanonicalIdsAndRetainsUnknownCountsAsNull()throws Exception{
        when(canonical.doc(1001)).thenReturn(view());mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(media))
            .andExpect(status().isOk()).andExpect(content().contentType(media)).andExpect(header().string("ETag","\"canonical-tag\""))
            .andExpect(header().string("Vary","Accept")).andExpect(jsonPath("$.inputModel").value("FOUNDATION")).andExpect(jsonPath("$.semester.id").value("21"))
            .andExpect(jsonPath("$.scope.groups[0].studentCount").value(org.hamcrest.Matchers.nullValue())).andExpect(jsonPath("$.sourceSemesterId").doesNotExist());verifyNoInteractions(old);
    }
    @Test void createUsesStrictCanonicalCommandAndReceiptHeaders()throws Exception{
        when(canonical.tao(any(),eq(key),any())).thenReturn(new DotXetFoundationDtos.Created(view(),false));
        mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content(body()))
            .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","false")).andExpect(header().string("Location",base+"/1001"));
        verify(canonical).tao(argThat(c->c.hocKyNguonId()==21),eq(key),any());verifyNoInteractions(oldWriter);
    }
    @Test void authAndCapabilityPrecedeInvalidPathAndContract()throws Exception{
        mvc.perform(get(base+"/bad").accept(media+",application/json")).andExpect(status().isUnauthorized());
        mvc.perform(post(base).header("Authorization","Bearer sv").accept(media).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());verifyNoInteractions(canonical,scope,old);
    }
    @Test void queryDomainDuplicatesAndUnsupportedAcceptAreRejected()throws Exception{
        for(String query:List.of("sourceSemesterId=7","semesterId=21&semesterId=22","semesterId=0"))mvc.perform(get(base+"?"+query).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(media+",application/json")).andExpect(status().isBadRequest());verifyNoInteractions(canonical,scope);
    }
    @Test void catalogForEditValidatesRoundContextBeforeExcludingItsOwnGroups()throws Exception{
        when(scope.catalog(eq(21L),isNull(),isNull(),isNull(),any(),eq(1001L))).thenReturn(new PhamViDtos.Catalog(4,"A".repeat(43),List.of(),0,20,0));
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/pham-vi-nguon?semesterId=21&roundId=1001").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk());
        var order=inOrder(canonical,scope);order.verify(canonical).yeuCauCungKy(1001,21);order.verify(scope).catalog(eq(21L),isNull(),isNull(),isNull(),any(),eq(1001L));
    }
    @Test void staleWriteIsReportedWithoutRetryAndNoFallbackToLegacy()throws Exception{
        when(canonical.capNhat(eq(1001L),any(),eq("\"stale\""),any())).thenThrow(new HocBongFailure(412,"VERSION_CONFLICT"));
        String update=body().replace("\"semesterId\":\"21\",","");
        mvc.perform(put(base+"/1001").header("Authorization","Bearer cv").accept(media).header("If-Match","\"stale\"").contentType(MediaType.APPLICATION_JSON).content(update))
            .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));verifyNoInteractions(oldWriter);
    }
    @Test void canonicalSqlUniqueConflictKeepsTheExistingRoundExistsError()throws Exception{
        when(canonical.tao(any(),eq(key),any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("SYN",new java.sql.SQLException("uq_kkht_round_foundation_number","23000",2601)));
        mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content(body()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUND_EXISTS"));
    }
}
