package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual HTTP dispatch/validation/access/serialization with business/Auth/TM doubles; no SQL claim. */
class DotXetNhomHttpTest {
    @Test void creationLookupIsActorBoundAndInvalidPathNamesRequestId()throws Exception{
        String lookup="/api/ctsv/hoc-bong/kkht/lenh-tao-dot/";
        mvc.perform(get(lookup+"BAD").header("Authorization","Bearer cv"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("requestId"));
        verifyNoInteractions(writer);
        when(writer.lookup(eq(key),any())).thenReturn(new DotXetDtos.CreationLookup(key.toString(),"1001"));
        mvc.perform(get(lookup+key).header("Authorization","Bearer cv"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.requestId").value(key.toString())).andExpect(jsonPath("$.roundId").value("1001"));
        verify(writer).lookup(eq(key),argThat(actor->actor.userId()==301));
    }
    @Test void listStillPassesSemesterAndPagingWithoutANumberFilter()throws Exception{
        when(writer.danhSach(eq(21L),any())).thenReturn(new DotXetNhomDtos.Page(List.of(),2,10,0));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId","21").param("page","2").param("size","10"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(10));
        verify(writer).danhSach(eq(21L),argThat(p->Arrays.equals(p,new int[]{2,10})));
    }
    @Test void listCanReadAcrossSemestersWithTenRowsAndStillRequiresReadAccess()throws Exception{
        when(writer.danhSach(isNull(),any())).thenReturn(new DotXetNhomDtos.Page(List.of(),0,10,0));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("size","10"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.size").value(10));
        verify(writer).danhSach(isNull(),argThat(p->Arrays.equals(p,new int[]{0,10})));
        clearInvocations(writer);
        mvc.perform(get(base).header("Authorization","Bearer sv").accept(media).param("size","10"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(writer);
    }
    @Test void optionalSemesterStillRejectsBlankMalformedAndDuplicateIds()throws Exception{
        for(String value:List.of("","0","01","bad"))
            mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId",value))
                .andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId","21","22"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(writer);
    }
    @Test void removedRoundNumberFilterIsRejectedBeforeTheListService()throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).param("semesterId","21").param("number","1"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(base).header("Authorization","Bearer sv").accept(media).param("semesterId","21").param("number","1"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(writer);
    }
    final String base="/api/ctsv/hoc-bong/kkht/dot-xet",media=DotXetNhomDtos.MEDIA_TYPE;
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final DotXetNhomService writer=mock(DotXetNhomService.class);final PhamViNhomService scopes=mock(PhamViNhomService.class);
    final UUID key=UUID.fromString("b1234567-1234-4234-8234-123456789012");MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv")){var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(principal);when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,principal));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());var access=new HocBongAccess(tx,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));var json=new ObjectMapper();
        var handler=new DotXetNhomHttp(auth,access,writer,scopes,json);
        @SuppressWarnings("unchecked") ObjectProvider<DotXetNhomHttp> provider=mock(ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(handler);
        mvc=MockMvcBuilders.standaloneSetup(new DotXetController(auth,access,mock(HocKyService.class),provider))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    PhamViNhomDtos.PhamVi scope(){var group=new PhamViNhomDtos.Nhom("1","K24",2024,"100","F","SYN","10","Q","SYN","20","SYN",1,1,false,false,List.of(new PhamViNhomDtos.ChuongTrinh("30","P","SYN","CN","21","2410")));
        return new PhamViNhomDtos.PhamVi("50",1,"groups","A".repeat(43),"B".repeat(43),List.of(group));}
    DotXetNhomDtos.View view(){return new DotXetNhomDtos.View(new DotXetNhomDtos.DotXet("1001","GROUPED",new HocKyHeThongDtos.HocKy("21","2510","SYN","2025-2026",1,null,null,true,null),1,"SYN","draft","301","5",false,"KHONG_LOC",1,scope()),"\"group-tag\"");}
    String body(){return "{\"semesterId\":\"21\",\"catalogRevision\":\""+"A".repeat(43)+"\",\"scope\":{\"mode\":\"groups\",\"groups\":[{\"groupId\":\"20\",\"membershipRevision\":1}]},\"ruleVersionId\":\"5\",\"applyGraduationEligibility\":false,\"programTypeFilter\":\"KHONG_LOC\"}";}
    @Test void groupedReadAndScopeHaveTheirOwnMediaAndExplicitDomainIds()throws Exception{
        when(writer.doc(1001)).thenReturn(view());
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(content().contentType(media))
            .andExpect(header().string("ETag","\"group-tag\"")).andExpect(header().string("Vary","Accept")).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.scope.groups[0].groupId").value("20")).andExpect(jsonPath("$.scope.groups[0].nationalMajorId").value("10"))
            .andExpect(jsonPath("$.scope.studentCount").doesNotExist());
        mvc.perform(get(base+"/1001/pham-vi").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(jsonPath("$.formatVersion").doesNotExist());

    }
    @Test void createUsesOnlyGroupKeysAndReturnsReceiptAndLocation()throws Exception{
        when(writer.tao(any(),eq(key),any())).thenReturn(new DotXetNhomDtos.Created(view(),false));
        mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType("application/json").header("Idempotency-Key",key).content(body()))
            .andExpect(status().isCreated()).andExpect(header().string("Location",base+"/1001")).andExpect(header().string("Idempotency-Replayed","false"));
        verify(writer).tao(argThat(c->c.semesterId()==21&&c.scope().groups().getFirst().groupId()==20&&c.scope().groups().getFirst().membershipRevision()==1),eq(key),any());
    }
    @Test void legacyMediaReaderIsStillNegotiatedWithoutChangingHistoricalLabels()throws Exception{
        when(writer.doc(1001)).thenReturn(view());
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(DotXetNhomDtos.LEGACY_MEDIA_TYPE))
            .andExpect(status().isOk()).andExpect(content().contentType(DotXetNhomDtos.LEGACY_MEDIA_TYPE))
            .andExpect(jsonPath("$.scope.groups[0].nationalMajorId").value("10"));
    }
    @Test void replayReturns200WithoutLosingTheCurrentEtag()throws Exception{
        when(writer.tao(any(),eq(key),any())).thenReturn(new DotXetNhomDtos.Created(view(),true));
        mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType("application/json").header("Idempotency-Key",key).content(body()))
            .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true")).andExpect(header().string("ETag","\"group-tag\""));
    }
    @Test void authenticationAndCapabilityPrecedeBadIdsAndMalformedAccept()throws Exception{
        mvc.perform(get(base+"/bad").accept(media+",application/json")).andExpect(status().isUnauthorized());
        mvc.perform(get(base+"/bad").header("Authorization","Bearer sv").accept(media+",application/json")).andExpect(status().isForbidden());
        verifyNoInteractions(writer,scopes);
    }
    @Test void duplicateIdsOldQueryNamesMalformedAcceptAndOversizedQAreRejected()throws Exception{
        for(String query:List.of("sourceSemesterId=7","semesterId=21&semesterId=22","semesterId=21&internalMajorId=10","semesterId=21&q="+"x".repeat(129)))
            mvc.perform(get("/api/ctsv/hoc-bong/kkht/pham-vi-nguon?"+query).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(media+";q=1")).andExpect(status().isBadRequest());verifyNoInteractions(writer,scopes);
    }
    @Test void catalogueForEditChecksRoundPeriodBeforeReadingOwnerAwareGroups()throws Exception{
        when(scopes.catalog(eq(21L),eq(1L),eq(100L),eq(20L),isNull(),any(),eq(1001L))).thenReturn(new PhamViNhomDtos.Catalog("A".repeat(43),List.of(),0,20,0));
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/pham-vi-nguon?semesterId=21&roundId=1001&cohortId=1&facultyId=100&programmeId=20").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk());
        var order=inOrder(writer,scopes);order.verify(writer).yeuCauCungKy(1001,21);order.verify(scopes).catalog(eq(21L),eq(1L),eq(100L),eq(20L),isNull(),any(),eq(1001L));
    }
    @Test void programmeSubsetCannotReachWriter()throws Exception{
        var invalid=body().replace("\"groupId\":\"20\"","\"groupId\":\"20\",\"programmeIds\":[\"30\"]");
        mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType("application/json").header("Idempotency-Key",key).content(invalid)).andExpect(status().isBadRequest());verifyNoInteractions(writer);
    }
    @Test void missingAndStaleEtagAreNotRetried()throws Exception{
        var update=body().replace("\"semesterId\":\"21\",","");
        when(writer.capNhat(eq(1001L),any(),any(),any())).thenAnswer(call->{
            pbl6.ctsv.hocbong.validation.HocBongEtagGuard.match(view().etag(),call.getArgument(2));return view();
        });
        mvc.perform(put(base+"/1001").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(update)).andExpect(status().isPreconditionRequired());
        when(writer.capNhat(eq(1001L),any(),eq("\"stale\""),any())).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(412,"VERSION_CONFLICT"));
        mvc.perform(put(base+"/1001").header("Authorization","Bearer cv").accept(media).header("If-Match","\"stale\"").contentType("application/json").content(update)).andExpect(status().isPreconditionFailed());
    }
}
