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
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.GroupDetail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
            return jdbc.queryForObject("SELECT id FROM dbo.[" + table
                    + "] WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?",
                    Long.class, sourceId, Long.toString(externalId));
        }
    }

    @Test
    void inactiveUnitsBlockStaffUntilTheSourceIsCorrected() throws Exception {
        var trace = synchronize(Set.of("units", "staff"));
        assertThat(trace.jdbc().queryForObject("""
                SELECT COUNT(*) FROM dbo.can_bo WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1
                """, Integer.class, trace.sourceId())).isEqualTo(223);
    }

    public static Trace synchronize(Set<String> resources) throws Exception {
        var ds = SyncTargetTestDatabase.dataSource();
        SisCsvFixture.replace(resources);
        try {
            return runGroups(ds, resources);
        } finally {
            // No follow-up test should inherit thousands of SIS rows or a reference to an inactive parent.
            SisCsvFixture.clear();
        }
    }

    private static Trace runGroups(DataSource ds, Set<String> resources) throws Exception {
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
                var first = dispatch(worker, source, resources);
                assertThat(first.status()).isEqualTo("PARTIAL");
                for (var item : first.items()) {
                    switch (item.resource()) {
                        case "staff" -> {
                            assertThat(item.status()).isEqualTo("FAILED");
                            assertThat(item.errorCode()).isEqualTo("PARENT_MISSING");
                            assertThat(item.runId()).isNotNull();
                        }
                        case "class-advisors" -> {
                            assertThat(item.status()).isEqualTo("SKIPPED");
                            assertThat(item.errorCode()).isEqualTo("PARENT_FAILED");
                            assertThat(item.runId()).isNull();
                        }
                        default -> assertThat(item.status()).as(item.resource()).isEqualTo("SUCCESS");
                    }
                }
                var tx = new TransactionTemplate(manager);
                assertThatThrownBy(() -> tx.execute(status -> port.acquireVerifiedSnapshotGate(resources)))
                        .isInstanceOf(FoundationSyncReadPort.ReadUnavailable.class)
                        .extracting("errorCode").isEqualTo("SYNC_DATA_INCONSISTENT");
                var trace = new Trace(jdbc, source, provider.epoch, port);
                var ids = List.of(trace.local("units", 13), trace.local("units", 18));
                checkInactiveUnits(trace, ids);

                // Exercise retry through real incremental exports, then return SIS to the raw CSV state.
                try {
                    assertThat(sis.update("UPDATE dbo.DonVi SET dang_hoat_dong=1 WHERE ID IN (13,18) AND dang_hoat_dong=0"))
                            .isEqualTo(2);
                    assertThat(dispatch(worker, source, Set.of("units")).status()).isEqualTo("SUCCESS");
                    var retry = await(worker, worker.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                            source, first.groupId(), "Retry after SIS correction", null, null, null)));
                    assertThat(retry.parentGroupId()).isEqualTo(first.groupId());
                    assertThat(retry.status()).isEqualTo("SUCCESS");
                    assertThat(retry.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                            .containsExactlyElementsOf(resources.contains("class-advisors")
                                    ? List.of("staff", "class-advisors") : List.of("staff"));
                } finally {
                    sis.update("UPDATE dbo.DonVi SET dang_hoat_dong=0 WHERE ID IN (13,18)");
                }
                assertThat(dispatch(worker, source, Set.of("units")).status()).isEqualTo("SUCCESS");
                checkInactiveUnits(trace, ids);
                var context = tx.execute(status -> port.acquireVerifiedSnapshotGate(resources));
                assertThat(context.sourceEpoch()).isEqualTo(provider.epoch);
                assertThat(context.sourceId()).isEqualTo(source);
                checkCheckpoints(trace, resources);
                return trace;
            }
        }
    }

    private static void checkInactiveUnits(Trace trace, List<Long> ids) {
        assertThat(trace.jdbc().queryForList("""
                SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=0
                AND ma_dinh_danh_ben_ngoai IN (N'13',N'18')
                """, Long.class, trace.sourceId())).containsExactlyInAnyOrderElementsOf(ids);
    }

    private static void checkCheckpoints(Trace trace, Set<String> resources) {
        var checkpoints = trace.jdbc().queryForList("""
                SELECT t.tai_nguyen, t.ct_version, l.id, l.goi_id, l.so_ban_ghi
                FROM dbo.dong_bo_trang_thai t JOIN dbo.dong_bo_luot l
                  ON l.id=t.luot_thanh_cong AND l.he_thong_nguon_id=t.he_thong_nguon_id
                 AND l.tai_nguyen=t.tai_nguyen
                 AND l.source_epoch=t.source_epoch AND l.den_version=t.ct_version
                WHERE t.he_thong_nguon_id=? AND t.source_epoch=? AND t.dang_ghi_do=0 AND l.trang_thai='SUCCESS'
                ORDER BY t.tai_nguyen
                """, trace.sourceId(), trace.epoch());
        assertThat(checkpoints).extracting(row -> row.get("tai_nguyen")).containsExactlyInAnyOrderElementsOf(resources);
        System.out.printf("SYNC09 source=%d epoch=%s checkpoints=%s%n", trace.sourceId(), trace.epoch(), checkpoints);
    }

    private static GroupDetail dispatch(SyncGroupOrchestrator worker, long source, Set<String> resources)
            throws InterruptedException {
        return await(worker, worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(source,
                SyncResourceRegistry.Scope.CUSTOM, List.copyOf(resources), "Synthetic SIS trace", null, null, null)));
    }

    private static GroupDetail await(SyncGroupOrchestrator worker, GroupDetail group) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofMinutes(12).toNanos();
        while ("RUNNING".equals(group.status()) && System.nanoTime() < deadline) {
            Thread.sleep(500);
            group = worker.getGroupDetail(group.groupId());
        }
        assertThat(group.status()).isNotEqualTo("RUNNING");
        return group;
    }
}
