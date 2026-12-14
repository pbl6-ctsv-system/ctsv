package pbl6.ctsv.foundation.sync;

import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic source and completed checkpoints, only for tests behind SyncTargetTestDatabase.guard. */
public record SyncReadFixture(long sourceId, String code, UUID epoch) {

    static final Set<String> DRL_15_RESOURCES = Set.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts",
            "national-majors", "staff", "programs", "classes",
            "students", "class-advisors", "class-officers", "academic-results", "conduct-class-assignments");

    public static SyncReadFixture create(JdbcTemplate jdbc, Set<String> resources) {
        String code = "S06-" + UUID.randomUUID();
        long id = SyncTestSupport.insertActiveSource(jdbc, code);
        var epoch = UUID.randomUUID();
        for (String resource : resources) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch,
                                                   ct_version, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 0, SYSUTCDATETIME())
                    """, id, resource, epoch);
        }
        return new SyncReadFixture(id, code, epoch);
    }

    public FoundationSyncReadPort port(JdbcTemplate jdbc) {
        return new JdbcFoundationSyncReadPort(jdbc, code, new SyncReadinessInspector());
    }

    static VerifiedSourceContext read(JdbcTemplate jdbc, long source, Set<String> resources) {
        String code = jdbc.queryForObject("SELECT ma FROM dbo.he_thong_ngoai WHERE id = ?", String.class, source);
        var port = new JdbcFoundationSyncReadPort(jdbc, code, new SyncReadinessInspector());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        return tx.execute(status -> port.acquireVerifiedSnapshotGate(resources));
    }

    static void assertRejected(JdbcTemplate jdbc, long source, String resource, String error) {
        assertThatThrownBy(() -> read(jdbc, source, Set.of(resource)))
                .isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                    assertThat(failure.httpStatus()).isEqualTo(503);
                    assertThat(failure.errorCode()).isEqualTo(error);
                });
    }
}
