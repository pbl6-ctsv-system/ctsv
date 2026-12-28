package pbl6.ctsv.hocbong.kkht.dotxet.entity;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.nhatky.entity.NhatKyHocBong;

import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.mapping.PersistentClass;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HocBongPersistenceMappingTest {

    @Test
    void mapsCanonicalPeriodWithLocalIdentityAndSmallintOrder() {
        withMapping(HocKyHocBong.class, "hb_hoc_ky", (metadata, entity) -> {
            assertColumn(metadata, entity, "academicYear", "nam_hoc", "nvarchar(9)", false);
            assertColumn(metadata, entity, "semesterOrder", "thu_tu_ky", "smallint", false);
            assertColumn(metadata, entity, "startDate", "ngay_bat_dau", "date", false);
            assertColumn(metadata, entity, "endDate", "ngay_ket_thuc", "date", true);
            assertColumn(metadata, entity, "status", "trang_thai", "nvarchar(32)", false);
        });
    }

    @Test
    void mapsFullSourceContextAndLocalConfirmation() {
        withMapping(AnhXaHocKyNguon.class, "hb_anh_xa_ky_nguon", (metadata, entity) -> {
            assertColumn(metadata, entity, "sourceSystem", "he_thong_nguon", "nvarchar(128)", false);
            assertColumn(metadata, entity, "sourceKind", "loai_ma", "nvarchar(128)", false);
            assertColumn(metadata, entity, "sourceSemesterCode", "ma_ky_nguon", "nvarchar(128)", false);
            assertColumn(metadata, entity, "sourceRoundCode", "ma_dot_nguon", "nvarchar(128)", true);
            assertColumn(metadata, entity, "hocKyId", "hoc_ky_id", "bigint", false);
            assertColumn(metadata, entity, "confirmedBy", "xac_nhan_boi", "bigint", false);
            assertColumn(metadata, entity, "confirmedAt", "xac_nhan_luc", "datetimeoffset(7)", false);
        });
    }

    @Test
    void mapsDraftColumnsAndLeavesRowversionOwnedBySqlServer() {
        withMapping(DotXet.class, "kkht_dot_xet", (metadata, entity) -> {
            // V64 enforces the choice of a Foundation term or a legacy pair with a SQL CHECK.
            assertColumn(metadata, entity, "hocKyId", "hoc_ky_id", "bigint", true);
            assertColumn(metadata, entity, "sourceMappingId", "anh_xa_ky_nguon_id", "bigint", true);
            assertColumn(metadata, entity, "hocKyFoundationId", "hoc_ky_foundation_id", "bigint", true);
            assertColumn(metadata, entity, "number", "so_dot", "int", false);
            assertColumn(metadata, entity, "name", "ten_dot", "nvarchar(512)", false);
            assertColumn(metadata, entity, "opensAt", "mo_luc", "datetimeoffset(7)", true);
            assertColumn(metadata, entity, "closedAt", "chot_luc", "datetimeoffset(7)", true);
            assertColumn(metadata, entity, "tuitionSnapshotAt", "moc_chot_hoc_phi", "datetimeoffset(7)", true);
            assertColumn(metadata, entity, "phienQuyTacId", "quy_tac_id", "bigint", true);
            assertColumn(metadata, entity, "status", "trang_thai", "nvarchar(32)", false);
            assertColumn(metadata, entity, "createdBy", "nguoi_tao_id", "bigint", false);
            assertColumn(metadata, entity, "phamViHienTaiId", "pham_vi_hien_tai_id", "bigint", true);
            assertColumn(metadata, entity, "maLenhTao", "ma_lenh_khoi_tao", "uniqueidentifier", true);
            assertColumn(metadata, entity, "bamLenhTao", "bam_lenh_khoi_tao", "binary(32)", true);
            assertColumn(metadata, entity, "version", "phien_ban_ky_thuat", "rowversion", false);
            assertThat(entity.getProperty("version").isInsertable()).isFalse();
            assertThat(entity.getProperty("version").isUpdateable()).isFalse();
            assertThat(entity.isVersioned()).isFalse();
        });
    }

    @Test
    void mapsRequiredGroupIdentityAndSavedMembershipRevision() {
        withMapping(NhomPhamVi.class, "kkht_nhom_pham_vi", (metadata, entity) -> {
            assertColumn(metadata, entity, "phamViId", "pham_vi_id", "bigint", false);
            assertColumn(metadata, entity, "groupId", "nhom_ctdt_id", "bigint", false);
            assertColumn(metadata, entity, "membershipRevision", "phien_thanh_vien", "int", false);
            assertColumn(metadata, entity, "groupName", "ten_nhom_snapshot", "nvarchar(256)", false);
            assertColumn(metadata, entity, "cohortId", "khoa_hoc_id", "bigint", true);
            assertColumn(metadata, entity, "cohortCode", "ma_khoa_snapshot", "nvarchar(128)", true);
            assertColumn(metadata, entity, "admissionYear", "nam_tuyen_sinh_snapshot", "int", true);
        });
    }

    @Test
    void HB04_057_mapsScopeRevisionAndBothSourceFingerprints() {
        withMapping(PhienPhamViDotXet.class, "kkht_pham_vi_dot", (metadata, entity) -> {
            assertColumn(metadata, entity, "dotXetId", "dot_xet_id", "bigint", false);
            assertColumn(metadata, entity, "revision", "phien_ban", "int", false);
            assertColumn(metadata, entity, "mode", "cach_chon", "nvarchar(16)", false);
            assertColumn(metadata, entity, "catalogRevision", "phien_nguon", "varchar(43)", false);
            assertColumn(metadata, entity, "membershipRevision", "phien_thanh_vien_nguon", "varchar(43)", true);
            assertColumn(metadata, entity, "createdBy", "tao_boi", "bigint", false);
            assertColumn(metadata, entity, "createdAt", "tao_luc", "datetimeoffset(7)", false);
            assertThat(entity.getTable().getColumns()).extracting(org.hibernate.mapping.Column::getName)
                    .doesNotContain("dinh_dang_pham_vi");
        });
    }

    @Test
    void HB04_058_mapsNationalMajorFacultyAndProgrammeSnapshotAfterV93() {
        withMapping(NhomPhamVi.class, "kkht_nhom_pham_vi", (metadata, entity) -> {
            assertColumn(metadata, entity, "nationalMajorId", "nganh_quoc_gia_id", "bigint", true);
            assertColumn(metadata, entity, "nationalMajorCode", "ma_nganh_quoc_gia_snapshot", "nvarchar(128)", true);
            assertColumn(metadata, entity, "nationalMajorName", "ten_nganh_quoc_gia_snapshot", "nvarchar(512)", true);
            assertColumn(metadata, entity, "facultyId", "don_vi_id", "bigint", true);
            assertColumn(metadata, entity, "facultyCode", "ma_don_vi_snapshot", "nvarchar(128)", true);
            assertColumn(metadata, entity, "facultyName", "ten_don_vi_snapshot", "nvarchar(512)", true);
            assertColumn(metadata, entity, "programmesJson", "ctdt_json", "nvarchar(max)", true);
            assertThat(entity.getTable().getColumns()).extracting(org.hibernate.mapping.Column::getName)
                    .doesNotContain("dinh_dang_pham_vi", "nganh_noi_bo_id", "chuong_trinh_dao_tao_id",
                            "ma_nganh_snapshot", "ten_nganh_snapshot", "ma_ctdt_snapshot", "ten_ctdt_snapshot",
                            "loai_ctdt_snapshot", "hoc_ky_bat_dau_ctdt_id", "ma_ky_bat_dau_ctdt_snapshot", "so_sv_nguon");
        });
    }

    @Test
    void mapsAuditActorAndRoleWithUnicodeSnapshotsAndNativeCorrelation() {
        withMapping(NhatKyHocBong.class, "hb_nhat_ky", (metadata, entity) -> {
            assertColumn(metadata, entity, "userId", "nguoi_dung_id", "bigint", false);
            assertColumn(metadata, entity, "roleId", "vai_tro_id", "bigint", false);
            assertColumn(metadata, entity, "objectType", "loai_doi_tuong", "nvarchar(128)", false);
            assertColumn(metadata, entity, "objectId", "doi_tuong_id", "bigint", false);
            assertColumn(metadata, entity, "phamVi", "pham_vi", "nvarchar(128)", false);
            assertColumn(metadata, entity, "action", "hanh_dong", "nvarchar(128)", false);
            assertColumn(metadata, entity, "beforeData", "du_lieu_truoc", "nvarchar(max)", true);
            assertColumn(metadata, entity, "afterData", "du_lieu_sau", "nvarchar(max)", false);
            assertColumn(metadata, entity, "reason", "ly_do", "nvarchar(max)", true);
            assertColumn(metadata, entity, "occurredAt", "thoi_diem", "datetimeoffset(7)", false);
            assertColumn(metadata, entity, "correlationId", "correlation_id", "uniqueidentifier", false);
        });
    }

    private static void withMapping(Class<?> type, String tableName, MappingAssertions assertions) {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.SQLServerDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .build();
        try {
            var metadata = new MetadataSources(registry).addAnnotatedClass(type).buildMetadata();
            var entity = metadata.getEntityBinding(type.getName());
            assertThat(entity.getTable().getName()).isEqualTo(tableName);
            assertThat(entity.getTable().getSchema()).isEqualTo("dbo");
            assertColumn(metadata, entity, "id", "id", "bigint", false);
            assertThat(entity.getIdentifier().getColumns().getFirst().isIdentity()).isTrue();
            assertions.verify(metadata, entity);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private static void assertColumn(Metadata metadata, PersistentClass entity, String property,
                                     String name, String sqlType, boolean nullable) {
        var columns = entity.getProperty(property).getColumns();
        assertThat(columns).as(property).hasSize(1);
        var column = columns.getFirst();
        assertThat(column.getName()).as(property).isEqualTo(name);
        assertThat(column.getSqlType(metadata)).as(name).isEqualTo(sqlType);
        assertThat(column.isNullable()).as(name).isEqualTo(nullable);
    }

    @FunctionalInterface
    private interface MappingAssertions {
        void verify(Metadata metadata, PersistentClass entity);
    }
}
