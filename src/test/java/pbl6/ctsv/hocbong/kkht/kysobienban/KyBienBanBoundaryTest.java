package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class KyBienBanBoundaryTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void strictConsentAndGeometryAreRequired()throws Exception {
        for(String body:List.of("{}","{\"geometry\":null,\"confirmReviewed\":true}","{\"geometry\":{\"page\":1,\"x\":0,\"y\":0,\"width\":100,\"height\":40},\"confirmReviewed\":false}","{\"geometry\":{\"page\":1.5,\"x\":0,\"y\":0,\"width\":100,\"height\":40},\"confirmReviewed\":true}","{\"geometry\":{\"page\":1,\"x\":-1,\"y\":0,\"width\":100,\"height\":40},\"confirmReviewed\":true}")) {
            var node=json.readTree(body);assertThatThrownBy(()->KyBienBanDtos.command(node)).isInstanceOf(HocBongFailure.class);
        }
        var ok=KyBienBanDtos.command(json.readTree("{\"geometry\":{\"page\":1,\"x\":0,\"y\":0,\"width\":100,\"height\":40},\"confirmReviewed\":true}"));assertThat(ok.geometry().width()).isEqualTo(100);
    }
    @Test void optionsReuseExplicitCommonCategoryAndCertificateIdsButNeverSelectArbitraryCategory() {
        var env=new MockEnvironment();var o=new KyBienBanOptions(env);assertThat(o.configured()).isFalse();UUID category=UUID.randomUUID();env.setProperty("ctsv.mghp.signing.category-id",category.toString());assertThat(o.category()).isEqualTo(category);
        UUID e=UUID.randomUUID(),c=UUID.randomUUID();env.setProperty("CA_DUT_SIGNER_E_CERTIFICATE_ID",e.toString());env.setProperty("CA_DUT_SIGNER_C_CERTIFICATE_ID",c.toString());
        assertThat(o.certificate(1)).isEqualTo(e);assertThat(o.certificate(2)).isEqualTo(c);assertThat(o.certificate(3)).isEqualTo(e);
        env.setProperty("ctsv.hocbong.signing.enabled","false");assertThat(o.configured()).isFalse();
    }
    @Test void permissionAndCanonicalRoleAreBothRequired() {
        var identities=mock(FoundationAccess.class);var roles=mock(FoundationRoleAccess.class);var authz=mock(FoundationAuthzPort.class);var auth=mock(AuthAccess.class);
        var p=new AuthAccess.Principal("issuer",UUID.randomUUID(),0);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(11,null,p));
        var a=new KyBienBanAccess(identities,roles,authz,auth);var caller=new HocBongAccess.Caller(p,null);
        when(authz.checkManagement(11,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.SIGN)).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(()->a.actor(caller)).isInstanceOf(HocBongFailure.class);verifyNoInteractions(roles);
        when(authz.checkManagement(11,FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.SIGN)).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        assertThatThrownBy(()->a.actor(caller)).isInstanceOf(HocBongFailure.class);
        when(roles.findActiveGlobalRole(11,"HOC_BONG","pho_hieu_truong")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(3)));
        assertThat(a.actor(caller).pht()).isEqualTo(3);assertThat(a.actor(caller).cv()).isNull();
    }
}
