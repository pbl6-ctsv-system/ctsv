package pbl6.ctsv.mghp.repository;

import java.sql.Date;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

/** Shared JDBC row conversion, preserving SQL Server date/time and column order. */
public final class MghpJdbcRows {

    private MghpJdbcRows() {
    }

    public static Map<String, Object> row(JdbcTemplate jdbc, String sql, Object... parameters) {
        var rows = rows(jdbc, sql, parameters);
        if (rows.isEmpty())
            throw IntakeProblem.missing();
        return rows.getFirst();
    }

    public static List<Map<String, Object>> rows(JdbcTemplate jdbc, String sql, Object... parameters) {
        return jdbc.query(sql, (row, index) -> {
            var result = new LinkedHashMap<String, Object>();
            for (int column = 1; column <= row.getMetaData().getColumnCount(); column++) {
                Object value = row.getObject(column);
                if (value instanceof Date date)
                    value = date.toLocalDate();
                else if (value != null
                        && "datetimeoffset".equalsIgnoreCase(row.getMetaData().getColumnTypeName(column)))
                    value = row.getObject(column, OffsetDateTime.class);
                result.put(row.getMetaData().getColumnLabel(column), value);
            }
            return result;
        }, parameters);
    }

}
