package pbl6.ctsv.hocbong.kkht.dotxet;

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
import pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC/access/strict request validation, Auth/Foundation/TM and application doubles. */
class HsiDuLieuHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final ChuanBiNhomService context=mock(ChuanBiNhomService.class);
    final DuLieuTheoKyService facts=mock(DuLieuTheoKyService.class);final ChuanBiDotXetService legacy=mock(ChuanBiDotXetService.class);
    final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7",media=DotXetNhomDtos.MEDIA_TYPE;MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(eq(p),anyBoolean())).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
        var access=new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));var handler=new ChuanBiNhomHttp(auth,access,context,facts);
        @SuppressWarnings("unchecked") ObjectProvider<ChuanBiNhomHttp> provider=mock(ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(handler);
        mvc=MockMvcBuilders.standaloneSetup(new ChuanBiDotXetController(auth,access,legacy,provider)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void permissionPrecedesMalformedIdMediaAndQueries()throws Exception{
        mvc.perform(get(base.replace("/7","/bad")+"/kiem-tra-du-lieu?fake=1").accept(media)).andExpect(status().isUnauthorized());
        mvc.perform(get(base.replace("/7","/bad")+"/kiem-tra-du-lieu?fake=1").header("Authorization","Bearer sv")).andExpect(status().isForbidden());verifyNoInteractions(facts,context,legacy);
    }
    @Test void currentRoundTagIsPassedToTheGuardedRead()throws Exception{
        mvc.perform(get(base+"/kiem-tra-du-lieu?notAssessed=true&page=1&size=10").header("Authorization","Bearer cv").header("If-Match","\"tag\"").accept(media)).andExpect(status().isOk()).andExpect(content().contentType(media)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Accept"));
        verify(facts).doc(eq(7L),eq("\"tag\""),argThat(p->p[0]==1&&p[1]==10),eq(true));verifyNoInteractions(legacy);
    }
    @Test void missingOrStaleTagCannotBeReportedAsSuccessfulCheck()throws Exception{
        when(facts.doc(eq(7L),isNull(),any(),any())).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(428,"PRECONDITION_REQUIRED"));
        mvc.perform(get(base+"/kiem-tra-du-lieu").header("Authorization","Bearer cv").accept(media)).andExpect(status().isPreconditionRequired());
        when(facts.doc(eq(7L),eq("\"old\""),any(),any())).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(412,"VERSION_CONFLICT"));
        mvc.perform(get(base+"/kiem-tra-du-lieu").header("Authorization","Bearer cv").header("If-Match","\"old\"").accept(media)).andExpect(status().isPreconditionFailed());
    }
    @Test void strictQueriesMediaAndReadBodyCannotReachTheSource()throws Exception{
        for(String suffix:List.of("?notAssessed=1","?page=0&page=1","?studentId=1","?size=101"))mvc.perform(get(base+"/kiem-tra-du-lieu"+suffix).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra-du-lieu").header("Authorization","Bearer cv").accept("application/json")).andExpect(status().isBadRequest());
        mvc.perform(get(base+"/kiem-tra-du-lieu").header("Authorization","Bearer cv").accept(media).content("{}")).andExpect(status().isBadRequest());verifyNoInteractions(facts,context);
    }
    @Test void longFactReadDoesNotRetainIdentityLocks()throws Exception{
        var held=new java.util.concurrent.atomic.AtomicBoolean();
        when(identities.identify(any(),anyBoolean())).thenAnswer(c->{held.set(true);return new FoundationAccess.Identity(301,null,c.getArgument(0));});
        doAnswer(c->{held.set(false);return null;}).when(manager).commit(any());
        when(facts.doc(anyLong(),any(),any(),any())).thenAnswer(c->{assertThat(held.get()).as("identity/grant TX committed before the long facts read").isFalse();return null;});
        mvc.perform(get(base+"/kiem-tra-du-lieu").header("Authorization","Bearer cv").header("If-Match","\"tag\"").accept(media)).andExpect(status().isOk());
    }
}
