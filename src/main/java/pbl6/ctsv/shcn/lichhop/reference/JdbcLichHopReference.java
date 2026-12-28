package pbl6.ctsv.shcn.lichhop.reference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;

/** Owner-authorized Foundation/Auth read projections; no cross-module entities or writes. */
public final class JdbcLichHopReference implements LichHopReference {
    private final JdbcTemplate jdbc;
    private final String source;

    public JdbcLichHopReference(JdbcTemplate jdbc, String source) {
        this.jdbc = jdbc;
        this.source = source;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Scheduling reference requires transaction");
    }

    @Override
    public long sourceId() {
        tx();
        if (source == null || source.isBlank())
            throw new LichHopFailure(503, "DEPENDENCY_UNAVAILABLE");
        var ids = jdbc.query("SELECT id FROM dbo.he_thong_ngoai WHERE ma=? AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), source);
        if (ids.size() != 1)
            throw new LichHopFailure(503, "DEPENDENCY_UNAVAILABLE");
        return ids.getFirst();
    }
}
