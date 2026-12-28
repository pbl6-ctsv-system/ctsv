import java.sql.SQLException;
import javax.net.ssl.SSLHandshakeException;

/** Probes deliberately fail if a wrong CA/name is accepted or runtime has DDL privileges. */
public final class CheckAccess {
    public static void main(String[] args) {
        String db = args[0], action = args[1];
        boolean negative = action.equals("wrong-ca") || action.equals("wrong-name");
        try {
            var ds = D2Target.dataSource(db, action.equals("wrong-name"));
            try (var c = ds.getConnection(); var s = c.createStatement()) {
                if (negative) throw new IllegalStateException("Invalid certificate accepted");
                if (!System.getenv("D2_USER").endsWith("_runtime")) throw new IllegalStateException("Not runtime");
                String other = db.equals("sis_demo") ? "ctsv_demo" : "sis_demo";
                try (var rs = s.executeQuery("""
                    SELECT HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CREATE TABLE'),
                           HAS_PERMS_BY_NAME('dbo.flyway_schema_history','OBJECT','UPDATE'),
                           HAS_PERMS_BY_NAME('dbo.flyway_schema_history','OBJECT','SELECT'),
                           IS_ROLEMEMBER('db_owner'),IS_SRVROLEMEMBER('sysadmin')
                    """)) {
                    if (!rs.next() || !"0".equals(rs.getString(1)) || !"0".equals(rs.getString(2))
                            || !"1".equals(rs.getString(3)) || !"0".equals(rs.getString(4))
                            || !"0".equals(rs.getString(5))) throw new IllegalStateException("Permission mismatch");
                }
                if (db.equals("sis_demo")) {
                    try (var ct = s.executeQuery("""
                            SELECT COUNT(*) FROM sys.change_tracking_tables
                            WHERE HAS_PERMS_BY_NAME('dbo.' + QUOTENAME(OBJECT_NAME(object_id)),
                                  'OBJECT','VIEW CHANGE TRACKING') = 1
                            """)) {
                        if (!ct.next() || ct.getInt(1) != 27) throw new IllegalStateException("Missing CT permission");
                    }
                    // The D4 retention exercise expired version 0. D7 must see the real v6 delta.
                    String sample = action.equals("access-v6") ? """
                            SELECT COUNT(*) FROM CHANGETABLE(CHANGES dbo.Nganh, 5) AS changes
                            JOIN dbo.Nganh n ON n.ID=changes.ID
                            WHERE n.ID=4101 AND n.MaNganh=N'D4N01' AND n.BatDau=N'2026'
                              AND changes.SYS_CHANGE_VERSION=6 AND CHANGE_TRACKING_CURRENT_VERSION()=6
                            """ : """
                            SELECT COUNT(*) FROM CHANGETABLE(CHANGES dbo.DanToc, 0) AS changes
                            JOIN dbo.DanToc d ON d.DanTocID=changes.DanTocID
                            WHERE d.MaDanToc=N'D2-SIMULATED-001'
                            """;
                    try (var rows = s.executeQuery(sample)) {
                        if (!rows.next() || rows.getInt(1) != 1) throw new IllegalStateException("CT sample missing");
                    }
                    System.out.println("SIS runtime CT 27/27, synthetic delta found");
                }
                boolean standalone = args[2].equals("standalone");
                try {
                    s.execute("USE " + other);
                    throw new IllegalStateException("Unexpected cross-database access");
                } catch (SQLException denied) {
                    if (denied.getErrorCode() != (standalone ? 911 : 916)) throw denied;
                }
                c.setAutoCommit(false);
                try {
                    s.execute("CREATE TABLE dbo.D2Denied(id int)");
                    throw new IllegalStateException("DDL accepted");
                } catch (SQLException denied) {
                    if (denied.getErrorCode() != 262) throw denied;
                } finally { c.rollback(); }
                System.out.println(db + " runtime SELECT OK, DDL denied, " +
                        (standalone ? "no SIS database" : "cross-DB denied"));
            }
        } catch (SQLException failure) {
            for (Throwable t = failure; t != null; t = t.getCause()) {
                if (negative && t instanceof SSLHandshakeException) {
                    System.out.println(db + " rejected " + action + " during TLS handshake");
                    return;
                }
            }
            System.err.println("Unexpected SQL error " + failure.getErrorCode());
            System.exit(1);
        }
    }
}
