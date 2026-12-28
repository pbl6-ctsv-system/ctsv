package pbl6.ctsv.shcn.lichhop.adapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.PeriodSlot;

/** Owner-authorized, read-only projections. Never imports Foundation entities. */
final class JdbcSchedulingSupport {
    private static final Logger LOG = LoggerFactory.getLogger(JdbcSchedulingSupport.class);

    private JdbcSchedulingSupport() {
    }

    static void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("SHCN scheduling adapter requires caller transaction");
        }
    }

    static void dates(LocalDate from, LocalDate until) {
        if (from == null || until == null || until.isBefore(from))
            throw new IllegalArgumentException("Invalid date range");
    }

    static void code(String value, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid scheduling reference code");
        }
    }

    static long source(JdbcTemplate jdbc, String sourceCode) {
        transaction();
        if (sourceCode == null || sourceCode.isBlank())
            throw unavailable();
        var sources = jdbc.query("SELECT id FROM dbo.he_thong_ngoai WHERE ma=? AND dang_hoat_dong=1",
                (row, index) -> row.getLong(1), sourceCode);
        if (sources.size() != 1)
            throw unavailable();
        return sources.getFirst();
    }

    private static SchedulingDataFailure unavailable() {
        return new SchedulingDataFailure("SHCN_NGUON_XEP_LICH_KHONG_SAN_SANG",
                "Cần cấu hình đúng một nguồn dữ liệu đang hoạt động cho SHCN.");
    }

    static PeriodSlot periods(ResultSet row, int maxPeriods) throws SQLException {
        Integer first = row.getObject("first_period", Integer.class),
                last = row.getObject("last_period", Integer.class);
        if (first == null || last == null || first < 1 || last < first || last > maxPeriods) {
            LOG.warn("SHCN scheduling skipped source interval with invalid period bounds");
            return null;
        }
        return new PeriodSlot(first, last);
    }
}
