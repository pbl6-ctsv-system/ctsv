package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Test-only bridge in src/test allowing foundation.authz SQL ITs to exercise real package-private Auth classes. */
public final class AuthzAuthTestBridge {

    private static final String TEST_ISSUER = "https://auth.ctsv.test";

    public record Handle(AuthService authService, AuthAdministration authAdmin, String issuer) {
        public AuthIdentityReadPort readPort() {
            return authService;
        }

        public String readEtag(AuthAccess.Principal actor, UUID target) {
            return authAdmin.read(actor, target).etag();
        }

        public void revokeRole(AuthAccess.Principal actor, UUID target, long roleId, String etag) {
            authAdmin.role(actor, target, roleId, etag, false);
        }

        public void disableAccount(AuthAccess.Principal actor, UUID target, String etag, String reason) {
            authAdmin.status(actor, target, etag, false, reason);
        }

        public AuthAccess.Principal principal(UUID accountId, long tokenVersion) {
            return new AuthAccess.Principal(issuer, accountId, tokenVersion);
        }
    }

    public static Handle create(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            Supplier<AuthAdminGuardHook> guardHookSupplier) {
        return create(jdbc, txManager, guardHookSupplier, Set.of("DAOTAO"));
    }

    public static Handle create(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            Supplier<AuthAdminGuardHook> guardHookSupplier,
            Set<String> trustedSources) {
        try {
            var gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            var kp = gen.generateKeyPair();
            var jwt = new AuthJwt(
                    TEST_ISSUER,
                    "ctsv",
                    "test-kid",
                    (RSAPrivateKey) kp.getPrivate(),
                    Map.of("test-kid", (RSAPublicKey) kp.getPublic()),
                    Clock.systemUTC());
            var repo = new AuthRepository(jdbc);
            var service = new AuthService(
                    repo, new AuthCredentials(), Clock.systemUTC(), jwt, new AuthLoginLimiter(false), trustedSources, txManager);
            var admin = new AuthAdministration(service, trustedSources, new ObjectMapper(), guardHookSupplier);
            return new Handle(service, admin, TEST_ISSUER);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static AuthFailure failure(int status, String code) {
        return new AuthFailure(status, code);
    }

    private AuthzAuthTestBridge() {}
}
