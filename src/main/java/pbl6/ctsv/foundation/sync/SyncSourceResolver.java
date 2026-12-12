package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.OptionalLong;

final class SyncSourceResolver {
    private SyncSourceResolver() {}

    static OptionalLong activeId(Connection connection, String code) throws SQLException {
        String sql = "SELECT id, dang_hoat_dong FROM dbo.he_thong_ngoai WHERE ma = ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setNString(1, code);
            try (var rows = statement.executeQuery()) {
                if (!rows.next() || !Boolean.TRUE.equals(rows.getObject(2))) {
                    return OptionalLong.empty();
                }
                return OptionalLong.of(rows.getLong(1));
            }
        }
    }
}
