package pbl6.ctsv.auth;

import java.util.Collection;
import java.util.Properties;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;

final class AuthTestDatabase {
    static final String NAME = "p03_ctsv_test_20261112";
    static DataSource source() throws Exception {
        if (Boolean.getBoolean("authz.test.enabled")) {
            return AuthzTestDatabase.source(AuthzTestDatabase.FRESH);
        }
        if (!Boolean.getBoolean("p03.test.enabled")) throw new IllegalStateException("P03 test opt-in required");
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[0-9]{1,5}") || Integer.parseInt(port) > 65535)
            throw new IllegalStateException("Local SQL port required");
        var properties = new Properties();
        properties.setProperty("integratedSecurity", "true");
        properties.setProperty("encrypt", "true");
        properties.setProperty("trustServerCertificate", "true");
        var source = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
            "jdbc:sqlserver://localhost:" + port + ";databaseName=" + NAME + ";connectRetryCount=0;loginTimeout=5;socketTimeout=30000;", properties);
        try (var c = source.getConnection(); var s = c.createStatement(); var r = s.executeQuery("""
            SELECT DB_NAME(), CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')), IS_MEMBER('db_owner'),
              (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'p03_test_owner'),
              SUSER_SNAME(owner_sid), SUSER_SNAME()
            FROM sys.databases WHERE database_id=DB_ID()
            """)) {
            if (!r.next() || !NAME.equals(r.getString(1)) || !"DEV2022".equals(r.getString(2))
                || r.getInt(3) != 1 || !"ctsv-mghp-p03-20261112".equals(r.getString(4))
                || !java.util.Objects.equals(r.getString(5),r.getString(6)))
                throw new IllegalStateException("P03 database identity or ownership mismatch");
        }
        return source;
    }
    static DataSource migrate() throws Exception {
        if (Boolean.getBoolean("authz.test.enabled")) {
            return AuthzTestDatabase.migrateFresh();
        }
        var ds = source();
        var f = Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();
        f.migrate();
        f.validate();
        return ds;
    }

    // Retire only fixture UUIDs supplied by this test process; preserve accounts and append-only history.
    static void cleanupOwnedAccounts(Collection<UUID> accountIds) throws Exception {
        var ids = accountIds.stream().distinct().sorted().toList();
        if (ids.isEmpty()) return;
        var ds = source(); // Re-check DB/instance/owner/marker before any cleanup write.
        var jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        tx.executeWithoutResult(ignored -> {
            for (var id : ids) {
                jdbc.update("""
                    SET NOCOUNT ON;
                    DECLARE @accountId uniqueidentifier = ?;
                    DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                    DELETE t FROM dbo.TaiKhoan_VaiTro t
                    JOIN dbo.VaiTro r ON r.ID=t.VaiTroID
                    WHERE t.TaiKhoanID=@accountId AND r.MaVaiTro=N'AUTH_ADMIN';
                    UPDATE dbo.TaiKhoan
                    SET TrangThai=0,PhienBanToken=PhienBanToken+1,
                        ThoiDiemCapNhat=CASE WHEN ThoiDiemCapNhat>@now THEN ThoiDiemCapNhat ELSE @now END
                    WHERE ID=@accountId;
                    UPDATE dbo.RefreshToken
                    SET ThuHoiLuc=CASE WHEN TaoLuc>@now THEN TaoLuc ELSE @now END
                    WHERE TaiKhoanID=@accountId AND ThuHoiLuc IS NULL;
                    """, id.toString());
            }
        });
    }
}
