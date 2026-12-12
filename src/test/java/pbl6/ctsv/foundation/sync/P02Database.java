package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

/** Shared fixture entry points use the same instance, owner, marker and opt-in guard as other SYNC tests. */
public final class P02Database {
    public static final String NAME = SyncTargetTestDatabase.DATABASE_NAME;

    public static DataSource source() throws SQLException {
        return SyncTargetTestDatabase.dataSource();
    }

    public static Connection open() throws SQLException {
        return source().getConnection();
    }

    public static void baseline() throws SQLException {
        SyncTargetTestDatabase.resetAndMigrate("2");
    }

    public static void migrate() throws SQLException {
        SyncTargetTestDatabase.migrateTo(null);
    }

    public static long scalar(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
