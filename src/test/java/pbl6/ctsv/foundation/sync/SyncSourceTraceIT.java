package pbl6.ctsv.foundation.sync;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.JdbcStaffReferenceRepository;
import pbl6.ctsv.foundation.repository.JdbcStudentReferenceRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource;

/** Real SIS HTTP, CT-26 and SQL Server. Only synthetic data on the two guarded test databases. */
public class SyncSourceTraceIT {
    private static final String CODE = "SYNC09-SYNTHETIC";

    public record Trace(JdbcTemplate jdbc, long sourceId, UUID epoch, FoundationSyncReadPort port) {
        public AcademicSemesterSource semesters(EntityManager em) {
            return new FoundationRepository(em, jdbc);
        }

        public StudentReferenceSource students() {
            return new JdbcStudentReferenceRepository(jdbc);
        }

        public StaffReferenceSource staff() {
            return new JdbcStaffReferenceRepository(jdbc);
        }

        public long local(String resource, long externalId) {
            String table = FoundationResourceCatalog.resource(resource).target();
            return SyncTargetTestSupport.localId(jdbc, table, sourceId, Long.toString(externalId));
        }
    }

    @Test
    void staffLinksToInactiveUnitsOnFirstSyncWithoutChangingSis() throws Exception {
        var trace = synchronize(Set.of("units", "staff"));
        assertThat(trace.jdbc().queryForObject("""
                SELECT COUNT(*) FROM dbo.can_bo WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1
                """, Integer.class, trace.sourceId())).isEqualTo(223);
    }

    public static Trace synchronize(Set<String> resources) throws Exception {
        var ds = SyncTargetTestDatabase.dataSource();
        SisCsvFixture.replace(resources);
        try {
            return runGroup(ds, resources);
        } finally {
            // No follow-up test should inherit thousands of SIS rows or a reference to an inactive parent.
            SisCsvFixture.clear();
        }
    }

    private static Trace runGroup(DataSource ds, Set<String> resources) throws Exception {
        var sis = new JdbcTemplate(ProviderTestDatabase.dataSource());
        assertThat(sis.queryForList("""
                SELECT c.DonViID FROM dbo.HoSoCanBo c LEFT JOIN dbo.DonVi u ON u.ID=c.DonViID
                WHERE u.ID IS NULL OR u.dang_hoat_dong=0
                """, Long.class)).containsExactlyInAnyOrder(13L, 18L);
        SyncTargetTestDatabase.resetAndMigrate(null).validate();
        var jdbc = new JdbcTemplate(ds);
        var manager = new DataSourceTransactionManager(ds);
        var inspector = new SyncReadinessInspector();
        var port = new JdbcFoundationSyncReadPort(jdbc, CODE, inspector);
        long source = insertActiveSource(jdbc, CODE);
        try (var provider = new P02ResourceProvider()) {
            provider.start();
            var props = new SyncOrchestratorProperties(true, CODE, provider.uri, provider.key,
                    SyncTargetTestDatabase.DATABASE_NAME, "DEV2022", null, 5000, 1, 120000);
            try (var worker = new SyncGroupOrchestrator(ds, manager, SyncDedicatedDataSource.wrapExternal(ds),
                    props, new SyncReconciler(), inspector)) {
                var request = new SyncGroupOrchestrator.DispatchCommand(source, SyncResourceRegistry.Scope.CUSTOM,
                        List.copyOf(resources), "Synthetic SIS trace", null, null, null);
                var group = awaitTerminalGroup(worker, worker.dispatch(request).groupId(), Duration.ofMinutes(12));
                assertThat(group.status()).isEqualTo("SUCCESS");
                assertThat(group.items()).hasSize(resources.size()).allSatisfy(item -> {
                    assertThat(item.status()).as(item.resource()).isEqualTo("SUCCESS");
                    assertThat(item.runId()).isNotNull();
                });
                var trace = new Trace(jdbc, source, provider.epoch, port);
                checkInactiveUnitLink(trace, 207, 13);
                checkInactiveUnitLink(trace, 210, 18);
                var context = new TransactionTemplate(manager).execute(status ->
                        port.acquireVerifiedSnapshotGate(resources));
                assertThat(context.sourceEpoch()).isEqualTo(provider.epoch);
                assertThat(context.sourceId()).isEqualTo(source);
                checkCheckpoints(trace, resources, group.groupId());
                return trace;
            }
        }
    }

    private static void checkInactiveUnitLink(Trace trace, long staff, long unit) {
        assertThat(trace.jdbc().queryForObject("""
                SELECT COUNT(*) FROM dbo.can_bo c
                JOIN dbo.don_vi u ON u.id=c.don_vi_nguon_id AND u.he_thong_nguon_id=c.he_thong_nguon_id
                JOIN dbo.dong_bo_hien_dien h ON h.he_thong_nguon_id=u.he_thong_nguon_id
                  AND h.tai_nguyen=N'units' AND h.local_id=u.id AND h.source_id=?
                WHERE c.he_thong_nguon_id=? AND c.id=? AND c.dang_hien_dien_nguon=1
                  AND c.don_vi_nguon_id_goc_nguon=? AND u.id=?
                  AND u.dang_hien_dien_nguon=0 AND h.dang_hien_dien=0
                """, Integer.class, unit, trace.sourceId(), trace.local("staff", staff),
                Long.toString(unit), trace.local("units", unit))).as("staff %d -> unit %d", staff, unit).isOne();
    }

    private static void checkCheckpoints(Trace trace, Set<String> resources, UUID groupId) {
        var checkpoints = trace.jdbc().queryForList("""
                SELECT t.tai_nguyen, t.ct_version, l.id, l.goi_id, l.so_ban_ghi
                FROM dbo.dong_bo_trang_thai t JOIN dbo.dong_bo_luot l
                  ON l.id=t.luot_thanh_cong AND l.he_thong_nguon_id=t.he_thong_nguon_id
                 AND l.tai_nguyen=t.tai_nguyen
                 AND l.source_epoch=t.source_epoch AND l.den_version=t.ct_version
                WHERE t.he_thong_nguon_id=? AND t.source_epoch=? AND t.dang_ghi_do=0 AND l.trang_thai='SUCCESS' AND l.goi_id=?
                ORDER BY t.tai_nguyen
                """, trace.sourceId(), trace.epoch(), groupId);
        assertThat(checkpoints).extracting(row -> row.get("tai_nguyen")).containsExactlyInAnyOrderElementsOf(resources);
        System.out.printf("SYNC09 source=%d epoch=%s checkpoints=%s%n", trace.sourceId(), trace.epoch(), checkpoints);
    }
}
