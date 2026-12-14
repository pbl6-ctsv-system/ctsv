package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

/** Test-only bridge in src/test allowing foundation.authz SQL ITs to exercise real package-private Auth classes. */
public final class AuthzAuthTestBridge {

    private static final String TEST_ISSUER = "https://auth.ctsv.test";
    private static final KeyPair SHARED_KEY_PAIR = generateRsaKeyPair();
    private static final AuthCredentials SHARED_CREDENTIALS = new AuthCredentials();
    private static final Argon2PasswordEncoder LEGACY_ENCODER = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    private static final ObjectMapper SHARED_MAPPER = new ObjectMapper();

    private static KeyPair generateRsaKeyPair() {
        try {
            var gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public record Handle(AuthService authService, AuthAdministration authAdmin, String issuer) {
        public AuthUserManagementPort management() {
            return new AuthUserManagement(authService, authAdmin, Set.of("DAOTAO"));
        }

        public boolean bootstrap(String username, String password) {
            return authAdmin.bootstrap(username, password);
        }

        public AuthAccess.Principal login(String username, String password) {
            var issued = authService.login(username, password, "127.0.0.1");
            return authService.verifyAccessToken(issued.response().accessToken());
        }

        public void changePassword(AuthAccess.Principal actor, String current, String replacement) {
            authService.changePassword(actor, current, replacement);
        }

        public void installLegacySecret(UUID account, String oldPassword) {
            String encoded = LEGACY_ENCODER.encode(oldPassword);
            authService.db.jdbc.update("""
                    UPDATE dbo.TaiKhoan SET MatKhauHash=?, PhienBanToken=PhienBanToken+1 WHERE ID=?
                    """, encoded, account.toString());
        }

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
        var jwt = new AuthJwt(
                TEST_ISSUER,
                "ctsv",
                "test-kid",
                (RSAPrivateKey) SHARED_KEY_PAIR.getPrivate(),
                Map.of("test-kid", (RSAPublicKey) SHARED_KEY_PAIR.getPublic()),
                Clock.systemUTC());
        var repo = new AuthRepository(jdbc);
        var service = new AuthService(
                repo, SHARED_CREDENTIALS, Clock.systemUTC(), jwt, new AuthLoginLimiter(false), trustedSources, txManager);
        var admin = new AuthAdministration(service, trustedSources, SHARED_MAPPER, guardHookSupplier);
        return new Handle(service, admin, TEST_ISSUER);
    }

    public static AuthFailure failure(int status, String code) {
        return new AuthFailure(status, code);
    }

    private AuthzAuthTestBridge() {}
}
