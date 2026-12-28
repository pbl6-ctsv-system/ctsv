package pbl6.ctsv.foundation.authz;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeployAdminBindingTest {
    @Test void requiresEffectiveSyncPermissionForTheNewUser() {
        var jdbc = mock(JdbcTemplate.class);
        var authz = mock(FoundationAuthzPort.class);
        var binding = new DeployAdminBinding(jdbc, authz);
        var account = UUID.randomUUID();
        String issuer = "https://issuer.invalid";
        var correlation = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(),eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(),eq(Long.class),eq(account.toString()),eq(issuer),eq(correlation.toString())))
                .thenReturn(17L);
        when(authz.checkPlatformPermission(17L,"ctsv.sync.manage"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        assertThrows(IllegalStateException.class, () -> binding.bindAdministrator(account,issuer,correlation));
        binding.bindAdministrator(account,issuer,correlation);
        verify(authz,times(2)).checkPlatformPermission(17L,"ctsv.sync.manage");
    }
}
