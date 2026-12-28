package pbl6.ctsv.auth;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Only a fresh synthetic D2 database may receive the initial demo administrator. */
@Component
@Profile("deploy")
final class DeployAuth implements ApplicationRunner {
    private static final String USER = "CTSV_AUTH_BOOTSTRAP_USERNAME";
    private static final String PASSWORD = "CTSV_AUTH_BOOTSTRAP_PASSWORD";

    private final AuthAdministration admin;
    private final AuthSettings settings;
    private final JdbcTemplate jdbc;
    private final AuthDemoBootstrapHook authz;
    private final Environment env;

    DeployAuth(AuthAdministration admin, AuthSettings settings, JdbcTemplate jdbc,
               AuthDemoBootstrapHook authz, Environment env) {
        this.admin = admin;
        this.settings = settings;
        this.jdbc = jdbc;
        this.authz = authz;
        this.env = env;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!env.getProperty("ctsv.auth.login-rate-limit-enabled", Boolean.class, false)
                || settings.trustedSources().isEmpty() || settings.trustedSources().stream().anyMatch(String::isBlank)) {
            throw new IllegalStateException("Deploy requires login limits and an explicit trusted source");
        }
        if (!settings.bootstrapEnabled()) {
            if (env.containsProperty(USER) || env.containsProperty(PASSWORD)) {
                throw new IllegalStateException("Remove bootstrap credentials from the regular service");
            }
            return;
        }
        String password = env.getRequiredProperty(PASSWORD);
        if (password.length() < 20 || !authz.isEmptyDemo() || !Integer.valueOf(0).equals(
                jdbc.queryForObject("SELECT COUNT(*) FROM dbo.TaiKhoan", Integer.class))) {
            throw new IllegalStateException("Initial demo administrator prerequisites not satisfied");
        }
        if (!admin.bootstrap(env.getRequiredProperty(USER), password, this::grantPlatformAccess)) {
            throw new IllegalStateException("Administrator bootstrap already consumed");
        }
    }

    // Called inside the Auth bootstrap transaction and lock. A missing permission rolls back both layers.
    private void grantPlatformAccess(UUID accountId) {
        UUID correlation = UUID.randomUUID();
        jdbc.update("""
                SET NOCOUNT ON;
                DECLARE @account uniqueidentifier=?, @correlation uniqueidentifier=?,
                        @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
                        @role bigint;
                IF (SELECT COUNT_BIG(*) FROM dbo.TaiKhoan) <> 1
                    THROW 51000, 'Demo identity already exists', 1;
                SELECT @role=ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER' AND TrangThai=1;
                INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES (@account,@role);
                INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,TacNhanHeThong,TaiKhoanDichID,HanhDong,VaiTroID)
                VALUES (NEWID(),@correlation,@now,'bootstrap',@account,'ACCOUNT_ROLE_GRANTED',@role);
                """, accountId.toString(), correlation.toString());
        authz.bindAdministrator(accountId, settings.issuer(), correlation);
    }
}
