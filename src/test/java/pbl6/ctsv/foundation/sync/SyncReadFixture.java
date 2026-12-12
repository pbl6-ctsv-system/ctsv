package pbl6.ctsv.foundation.sync;

import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

/** Synthetic source and completed checkpoints, only for tests behind SyncTargetTestDatabase.guard. */
public record SyncReadFixture(long sourceId, String code, UUID epoch) {
    public static SyncReadFixture create(JdbcTemplate jdbc, Set<String> resources) {
        String code = "S06-" + UUID.randomUUID();
        long id = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(jdbc, code);
        var epoch = UUID.randomUUID();
        for (String resource : resources) {
            if (resource.equals("units")) {
                jdbc.update("""
                        INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo,
                                             con_tro_sau, trang_thai, thoi_diem_ket_thuc)
                        VALUES (?, N'units', N'full', ?, N'success', SYSUTCDATETIME())
                        """, id, epoch + ":0");
            } else {
                jdbc.update("""
                        INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch,
                                                       ct_version, thoi_diem_thanh_cong_cuoi)
                        VALUES (?, ?, ?, 0, SYSUTCDATETIME())
                        """, id, resource, epoch);
            }
        }
        return new SyncReadFixture(id, code, epoch);
    }

    public FoundationSyncReadPort port(JdbcTemplate jdbc) {
        return new JdbcFoundationSyncReadPort(jdbc, code, new SyncReadinessInspector());
    }
}
