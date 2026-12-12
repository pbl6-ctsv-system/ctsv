package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.ChuanBiDotXetController;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiDotXetService;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HB037-01/03/04/05/06: real MVC/controller/access; Auth/Foundation/service/TX mocked. */
class ChuanBiDotXetHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);
    final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    final ChuanBiDotXetService service=mock(ChuanBiDotXetService.class);
    MockMvc mvc;
    final String path="/api/ctsv/hoc-bong/kkht/dot-xet/7/ngu-canh-chuan-bi";
    @BeforeEach void setup(){
        for(String token:List.of("cv","student","admin")){
            var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);
            when(auth.verifyAccessToken(token)).thenReturn(principal);
            long user=token.equals("cv")?301:302;
            when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(user,null,principal));
        }
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv"))
            .thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(roles.findActiveGlobalRole(302,"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());
        when(manager.getTransaction(any())).thenAnswer(call->new SimpleTransactionStatus());
        mvc=MockMvcBuilders.standaloneSetup(new ChuanBiDotXetController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,null))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void returnsWhitelistedSavedContextAndDistinctTags() throws Exception {
        var round=new DotXetDtos.ChiTietDotXet("7","21",1,"Đợt 1","draft","301",
            new HocKyDtos.HocKyDto("10","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,"12",false,"KHONG_LOC",1);
        var scope=new PhamViDtos.ProgramVersion(3,"17",1,"groups","A".repeat(43),"B".repeat(43),
            List.of(new PhamViDtos.ProgramGroup("20","N","Ngành","9007199254740993","P","CTĐT",null,"21","2510",0)),"2026-11-30T00:00Z","301");
        when(service.doc(7)).thenReturn(new ChuanBiDotXetDtos.View(new ChuanBiDotXetDtos.NguCanh(round,"\"roundTag\"",scope),"\"contextTag\""));
        var response=mvc.perform(get(path).header("Authorization","Bearer cv")).andExpect(status().isOk())
            .andExpect(header().string("ETag","\"contextTag\""))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.roundEtag").value("\"roundTag\""))
            .andExpect(jsonPath("$.round.inputRevision").value(1))
            .andExpect(jsonPath("$.scope.groups[0].programId").value("9007199254740993"))
            .andReturn().getResponse();
        assertThat(new ObjectMapper().readTree(response.getContentAsByteArray()).properties()).extracting(Map.Entry::getKey)
            .containsExactly("round","roundEtag","scope");
    }
    @Test void anonymousCannotRead() throws Exception {mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));verifyNoInteractions(service,identities);}
    @ParameterizedTest @CsvSource({"student","admin"})
    void capabilityPrecedesValidationAndLookup(String token) throws Exception {mvc.perform(get(path.replace("/7/","/bad/")).header("Authorization","Bearer "+token))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));verifyNoInteractions(service);}
    @Test void rejectsClientConfigurationQueryAndGetBody() throws Exception {
        mvc.perform(get(path).queryParam("ruleVersionId","12").header("Authorization","Bearer cv")).andExpect(status().isBadRequest());
        mvc.perform(get(path).content("{}").header("Authorization","Bearer cv")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void rejectsMalformedId() throws Exception {mvc.perform(get(path.replace("/7/","/0/")).header("Authorization","Bearer cv")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
    @ParameterizedTest @CsvSource({"404,NOT_FOUND","409,ROUND_NOT_EDITABLE","409,LEGACY_ROUND_RECONCILIATION_REQUIRED","409,RULE_OPTIONS_INVALID","503,DEPENDENCY_UNAVAILABLE"})
    void keepsProblemContract(int status,String code) throws Exception {
        when(service.doc(7)).thenThrow(new HocBongFailure(status,code));
        mvc.perform(get(path).header("Authorization","Bearer cv")).andExpect(status().is(status))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
