package pbl6.ctsv.hocbong.access;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller.QuyTacController;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HBAZ-T04: a legacy global grant alone must never authorize the cutover API. */
class HocBongAuthzMvcTest {
    @Test void legacyGrantAloneDoesNotAuthorizeRulesRead() throws Exception {
        var auth=mock(AuthAccess.class);
        var identities=mock(FoundationAccess.class);
        var roles=mock(FoundationRoleAccess.class);
        var authz=mock(pbl6.ctsv.foundation.api.FoundationAuthzPort.class);
        when(authz.checkManagement(anyLong(),any(),anyString())).thenReturn(pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.deny(pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        var manager=mock(PlatformTransactionManager.class);
        var service=mock(QuyTacService.class);
        var principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
        when(auth.verifyAccessToken("synthetic")).thenReturn(principal);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(identities.identify(eq(principal),anyBoolean())).thenReturn(new FoundationAccess.Identity(10,null,principal));
        when(roles.findActiveGlobalRole(10,"HOC_BONG","hoc_bong_chuyen_vien"))
            .thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(20)));
        var mvc=MockMvcBuilders.standaloneSetup(new QuyTacController(auth,new HocBongAccess(manager,identities,roles,authz),service,new ObjectMapper().findAndRegisterModules()))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/phien-quy-tac").header("Authorization","Bearer synthetic"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verifyNoInteractions(service);
    }

    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final FoundationAuthzPort port=mock(FoundationAuthzPort.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final QuyTacService rules=mock(QuyTacService.class);
    final AuthAccess.Principal caller=new AuthAccess.Principal("SYN-HBAZ",UUID.randomUUID(),0);
    Set<String> permissions=Set.of();MockMvc mvc;
    @BeforeEach void setup(){
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(auth.verifyAccessToken("cv")).thenReturn(caller);
        when(identities.identify(caller,false)).thenReturn(new FoundationAccess.Identity(10,null,caller));
        when(roles.findActiveGlobalRole(10,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(99)));
        when(port.checkManagement(eq(10L),eq(FoundationAuthzPort.SubsystemCode.HOC_BONG),anyString())).thenAnswer(i->permissions.contains(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc=MockMvcBuilders.standaloneSetup(new QuyTacController(auth,new HocBongAccess(manager,identities,roles,port),rules,new ObjectMapper().findAndRegisterModules()))
          .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor trusted(){return r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(10,null,100L));return r;};}
    @Test void canonicalReadUsesTrustedIdentityAndNeverLegacyRoleOrNetworkInTransaction()throws Exception{
        permissions=Set.of(QuyenHocBong.READ);
        mvc.perform(get("/api/ctsv/hoc-bong/quan-ly/kkht/phien-quy-tac/bad").with(trusted()).header("Authorization","Bearer cv"))
          .andExpect(status().isBadRequest());
        verify(port).checkManagement(10,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.READ);verifyNoInteractions(identities,roles,rules);verify(auth,never()).requireCtsvAccess(any(),any());
    }
    @Test void readOnlyCannotWriteAndManageDoesNotImplicitlyGrantRead()throws Exception{
        permissions=Set.of(QuyenHocBong.READ);
        mvc.perform(post("/api/ctsv/hoc-bong/quan-ly/kkht/phien-quy-tac").with(trusted()).header("Authorization","Bearer cv").content("broken"))
          .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        permissions=Set.of(QuyenHocBong.MANAGE);
        mvc.perform(get("/api/ctsv/hoc-bong/quan-ly/kkht/phien-quy-tac/bad").with(trusted()).header("Authorization","Bearer cv"))
          .andExpect(status().isForbidden());verifyNoInteractions(rules);
    }
    @Test void configPermissionIsIndependentOfRoundManage()throws Exception{
        permissions=Set.of(QuyenHocBong.CONFIG);
        mvc.perform(post("/api/ctsv/hoc-bong/quan-ly/kkht/phien-quy-tac").with(trusted()).header("Authorization","Bearer cv").contentType("application/json").content("broken"))
          .andExpect(status().isBadRequest());
        verify(port).checkManagement(10,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.CONFIG);
        verifyNoInteractions(rules);
    }
    @Test void legacyAndCanonicalBothUseLiveDenialAndReloadHint()throws Exception{
        when(port.checkManagement(anyLong(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        for(String prefix:new String[]{"/api/ctsv/hoc-bong","/api/ctsv/hoc-bong/quan-ly"})
          mvc.perform(get(prefix+"/kkht/phien-quy-tac/bad").with(trusted()).header("Authorization","Bearer cv"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED_BY_KILLSWITCH"))
            .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES")).andExpect(header().string("Cache-Control","no-store"));
        verifyNoInteractions(rules);
    }
    @Test void managementRequiresTrustedStaffIdentityEvenWithReadPermission()throws Exception{
      permissions=Set.of(QuyenHocBong.READ);
      mvc.perform(get("/api/ctsv/hoc-bong/quan-ly/kkht/phien-quy-tac/bad").with(r->{FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(10,100L,null));return r;}).header("Authorization","Bearer cv"))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));verifyNoInteractions(rules);
    }
    @Test void diagnosticsRequiresTheSameTrustedStaffIdentityBeforeReadingFacts(){
      permissions=Set.of(QuyenHocBong.READ);var facts=mock(pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService.class);
      var adapter=new pbl6.ctsv.hocbong.kkht.dotxet.controller.ChuanBiNhomHttp(auth,new HocBongAccess(manager,identities,roles,port),mock(pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiNhomService.class),facts);
      var request=new org.springframework.mock.web.MockHttpServletRequest("GET","/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/7/kiem-tra-du-lieu");request.addHeader("Authorization","Bearer cv");FoundationAuthzRequestContext.bindIdentity(request,new FoundationAuthzPort.UserIdentity(10,99L,null));
      org.assertj.core.api.Assertions.assertThatThrownBy(()->adapter.check("7",request)).hasMessage("PERMISSION_DENIED");verifyNoInteractions(facts,identities);
    }
}
