import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Guarded rehearsal only. Never points at DEV and never cleans/repairs/replays history. */
public final class UpgradeAuthz {
    private static final String CLONE = "ctsv_authz_upgrade_test_20261214";
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    public static void main(String[] args) throws Exception {
        require(args.length == 1 && Set.of("97", "98", "99").contains(args[0]), "Explicit reviewed target 97, 98 or 99 required");
        var source = guardedSource();
        var flyway = Flyway.configure().dataSource(source).locations("filesystem:src/main/resources/db/migration")
                .target(args[0]).cleanDisabled(true).baselineOnMigrate(false).validateOnMigrate(true)
                .outOfOrder(false).load();
        // migrate() validates applied history while accepting the exact pending sequence below.
        // A standalone validate() before migration rejects expected pending versions.
        var current = flyway.info().current();
        require(current != null, "Applied history required");
        int before = Integer.parseInt(current.getVersion().getVersion());
        int target = Integer.parseInt(args[0]);
        require(before >= 76 && before <= target, "Unexpected clone version " + before);
        var pending = Arrays.stream(flyway.info().pending()).map(m -> Integer.parseInt(m.getVersion().getVersion()))
                .filter(v -> v <= target).toList();
        var expected = java.util.stream.IntStream.rangeClosed(before + 1, target).boxed().toList();
        require(pending.equals(expected), "Unexpected pending migration sequence: " + pending);
        var result = flyway.migrate();
        require(result.migrationsExecuted == target - before, "Unexpected applied migration count");
        flyway.validate();
        require(args[0].equals(flyway.info().current().getVersion().getVersion()), "Final history mismatch");
        System.out.println("UPGRADE_CLONE_PASS database=" + CLONE + " from=" + before + " to=" + target
                + " applied=" + result.migrationsExecuted + " validate=PASS outOfOrder=false cleanDisabled=true");
    }

    static SimpleDriverDataSource guardedSource() throws Exception {
        var source = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
                "jdbc:sqlserver://localhost:56826;databaseName=" + CLONE
                + ";integratedSecurity=true;encrypt=true;trustServerCertificate=true;loginTimeout=5;connectRetryCount=0",
                new Properties());
        try (var c = source.getConnection(); var s = c.createStatement(); var r = s.executeQuery("""
                SELECT DB_NAME(), CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                       SUSER_SNAME(owner_sid), ORIGINAL_LOGIN(),
                       (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                        WHERE class=0 AND name=N'ctsv_authz_upgrade_owner')
                FROM sys.databases WHERE database_id=DB_ID()
                """)) {
            require(r.next() && CLONE.equals(r.getString(1)) && "DEV2022".equals(r.getString(2))
                    && Objects.equals(r.getString(3), r.getString(4))
                    && "ctsv-authz-upgrade-20261214".equals(r.getString(5)), "Clone instance/owner/marker mismatch");
        }
        return source;
    }
}
