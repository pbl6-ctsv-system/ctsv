package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** SYNC-08A on the guarded CTSV test database with the V93 migration supplied by Học bổng. */
class SyncRetirementUpgradeIT {

    @Test
    void upgradeFromV86ProtectsActiveGroupsAndPreservesDirectIdsAndHistoryAtV93() throws Exception {
        SyncTargetTestDatabase.resetAndMigrate("86").validate();
        var ds = SyncTargetTestDatabase.dataSource();
        var jdbc = new JdbcTemplate(ds);
        var source = SyncReadFixture.create(jdbc, Set.of("internal-majors", "programs"));
        jdbc.update("""
                UPDATE dbo.dong_bo_trang_thai SET ct_version=CASE tai_nguyen WHEN N'programs' THEN 11 ELSE 7 END
                WHERE he_thong_nguon_id=?
                """, source.sourceId());
        var groupId = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,
                    chu_so_huu,tong_so_muc)
                VALUES(?,?,N'CUSTOM',N'["internal-majors"]',N'RUNNING',NEWID(),1)
                """, groupId, source.sourceId());
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai)
                VALUES(?,N'internal-majors',1,N'RUNNING')
                """, groupId);
        Long national = jdbc.queryForObject("""
                INSERT dbo.nganh_quoc_gia(ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id VALUES(N'QG-UP',?,N'7001')
                """, Long.class, source.sourceId());
        Long internal = jdbc.queryForObject("""
                INSERT dbo.nganh_noi_bo(ma,nganh_quoc_gia_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id VALUES(N'NB-UP',?,?,N'8001')
                """, Long.class, national, source.sourceId());
        var programmeIds = jdbc.queryForList("""
                INSERT dbo.chuong_trinh_dao_tao(ma,nganh_noi_bo_id,nganh_quoc_gia_id,nganh_quoc_gia_id_goc_nguon,
                    he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id
                VALUES(N'CT-UP',?,?,N'7001',?,N'9001'),(N'CT-NULL',?,NULL,NULL,?,N'9002')
                """, Long.class, internal, national, source.sourceId(), internal, source.sourceId());
        SyncTargetTestDatabase.migrateTo("92").validate();
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("93"), 51993);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nganh_noi_bo WHERE id=?", Integer.class, internal))
                .isOne();
        jdbc.update("""
                UPDATE dbo.dong_bo_goi_muc SET trang_thai=N'SUCCESS',thoi_diem_ket_thuc=SYSUTCDATETIME()
                WHERE goi_id=?
                """, groupId);
        jdbc.update("""
                UPDATE dbo.dong_bo_goi SET trang_thai=N'SUCCESS',so_muc_thanh_cong=1,thoi_diem_ket_thuc=SYSUTCDATETIME()
                WHERE id=?
                """, groupId);
        // A standalone run blocks retirement even with no RUNNING group.
        UUID run = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                        source_epoch,che_do,tu_version,den_version,as_of,trang_thai)
                VALUES(?,?,N'programs',1,NEWID(),NEWID(),?,N'full',NULL,12,SYSUTCDATETIME(),N'RUNNING')
                """, run, source.sourceId(), source.epoch());
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("93"), 51993);
        jdbc.update("UPDATE dbo.dong_bo_luot SET trang_thai=N'SUCCESS' WHERE id=?", run);
        var flyway = SyncTargetTestDatabase.migrateTo("93");
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("93");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.nganh_noi_bo')
                    OR (object_id=OBJECT_ID('dbo.chuong_trinh_dao_tao')
                        AND name IN ('nganh_noi_bo_id','nganh_noi_bo_id_goc_nguon'))
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND source_epoch=?
                    AND ((tai_nguyen=N'internal-majors' AND ct_version=7) OR (tai_nguyen=N'programs' AND ct_version=11))
                """, Integer.class, source.sourceId(), source.epoch())).isEqualTo(2);
        try (var connection = ds.getConnection()) {
            var detail = new SyncGroupStore().readGroupDetail(connection, groupId);
            assertThat(detail.items()).singleElement().satisfies(item -> {
                assertThat(item.resource()).isEqualTo("internal-majors");
                assertThat(item.status()).isEqualTo("SUCCESS");
            });
        }
        assertThat(jdbc.queryForObject("""
                SELECT nganh_quoc_gia_id_goc_nguon FROM dbo.chuong_trinh_dao_tao
                WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=N'9001'
                """, String.class, source.sourceId())).isEqualTo("7001");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_luot WHERE id=?", String.class, run))
                .isEqualTo("SUCCESS");
        var catalog = new NhomCtdtDanhMucRepository(jdbc, new ObjectMapper());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var programmes = tx.execute(status -> catalog.doc().programmes());
        assertThat(programmes).filteredOn(p -> programmeIds.contains(p.id()))
                .extracting(p -> p.code(), p -> p.nationalMajorId())
                .containsExactlyInAnyOrder(tuple("CT-UP", national), tuple("CT-NULL", null));
        SyncOrchestrationSchemaAndLifecycleIT.assertHibernateValidate(ds);
    }
}
