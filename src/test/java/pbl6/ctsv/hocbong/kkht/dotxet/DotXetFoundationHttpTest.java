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
    final String base="/api/ctsv/hoc-bong/kkht/dot-xet",media=DotXetFoundationDtos.MEDIA_TYPE;
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final UUID key=UUID.fromString("a1234567-1234-4234-8234-123456789012");MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv")){var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(principal);when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,principal));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());var access=new HocBongAccess(tx,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));var json=new ObjectMapper();
        mvc=MockMvcBuilders.standaloneSetup(new DotXetController(auth,access,mock(HocKyService.class),null)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }

    /** NCTDT retires HTTP formats1–5; current success/strict/CAS cases live in DotXetNhomHttpTest + PhamViReadHttpTest. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"application/json","*/*","application/vnd.ctsv.hocbong.foundation-1+json","application/vnd.ctsv.hocbong.groups-1+json"})
    void retiredRepresentationsCannotReachAnyLegacyService(String retired)throws Exception{
        for(var request:List.of(get(base),get(base+"/1001"),get(base+"/1001/pham-vi"),get("/api/ctsv/hoc-bong/kkht/pham-vi-nguon"),post(base).content("broken"),put(base+"/bad").content("broken")))
            mvc.perform(request.header("Authorization","Bearer cv").accept(retired)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTRACT_UPGRADE_REQUIRED")).andExpect(header().string("Cache-Control","no-store"));

    }
    @Test void missingAcceptIsRetiredInsteadOfSilentlyDispatchingLegacy()throws Exception{
        mvc.perform(get(base).header("Authorization","Bearer cv")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTRACT_UPGRADE_REQUIRED"));

    }
    @Test void currentContractWithoutConfiguredHandlerFailsClosedWithoutLegacyFallback()throws Exception{
        mvc.perform(get(base+"/1001").header("Authorization","Bearer cv").accept(DotXetNhomDtos.MEDIA_TYPE)).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));

    }
    @Test void authenticationAndCapabilityStillPrecedeRetirementOrInvalidInput()throws Exception{
        for(String media:List.of("application/json",DotXetNhomDtos.MEDIA_TYPE)){
            mvc.perform(get(base+"/bad").accept(media)).andExpect(status().isUnauthorized());
            mvc.perform(post(base).header("Authorization","Bearer sv").accept(media).content("broken")).andExpect(status().isForbidden());
        }

    }
}
