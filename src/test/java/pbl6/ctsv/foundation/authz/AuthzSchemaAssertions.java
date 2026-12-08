package pbl6.ctsv.foundation.authz;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.hibernate.Session;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import pbl6.ctsv.foundation.entity.NguoiDung;
import pbl6.ctsv.foundation.entity.PhanQuyenNguoiDung;
import pbl6.ctsv.foundation.entity.VaiTro;

import static org.assertj.core.api.Assertions.assertThat;

/** Shared assertions over an explicit SQL source; contains no JUnit lifecycle or mutable test fields. */
final class AuthzSchemaAssertions {
    private final DataSource source;
    private final JdbcTemplate jdbc;

    AuthzSchemaAssertions(DataSource source) {
        this.source = source;
        this.jdbc = new JdbcTemplate(source);
    }

    void assertM1TablesAndCatalogue() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID('dbo.nguoi_dung') AND name = 'authz_version'
                """, Integer.class))
                .as("M1 user authorization version")
                .isEqualTo(1);

        for (String table : List.of(
                "quyen", "vai_tro_tran_quyen", "vai_tro_quyen", "phan_quyen_nguoi_dung_tu_choi",
                "authz_catalog_meta", "nhat_ky_phan_quyen", "authz_idempotency_receipt")) {
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys.tables WHERE object_id = OBJECT_ID(?)",
                    Integer.class, "dbo." + table))
                    .as(table)
                    .isEqualTo(1);
        }

        assertThat(jdbc.queryForList(
                "SELECT version FROM dbo.flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
                String.class))
                .containsExactlyElementsOf(IntStream.rangeClosed(1, AuthzTestDatabase.LATEST_VERSION)
                        .mapToObj(Integer::toString)
                        .toList());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.authz_catalog_meta WHERE id = 1 AND catalog_version = 2",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.vai_tro WHERE ma = 'admin_ctsv'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.quyen", Integer.class)).isEqualTo(19);
    }

    void assertL2IndexesMatchAssignmentKeys() {
        assertIndex(
                "RLKhoaDot", "IX_RLKhoaDot_Authz_DaiDien",
                List.of("DaiDienKhoaID ASC", "DotID DESC"), Set.of("KhoaID"),
                "DaiDienKhoaIDISNOTNULL", false);
        assertIndex(
                "RLLopDot", "IX_RLLopDot_Authz_GVCN",
                List.of("GVCNID ASC", "KhoaDotID DESC"), Set.of("LopID", "LopTruongID"),
                "GVCNIDISNOTNULL", false);
        assertIndex(
                "RLLopDot", "IX_RLLopDot_Authz_LopTruong",
                List.of("LopTruongID ASC", "KhoaDotID DESC"), Set.of("LopID", "GVCNID"),
                "LopTruongIDISNOTNULL", false);
        assertIndex(
                "RLDot", "IX_RLDot_Authz_TrangThai",
                List.of("TrangThai ASC", "ID DESC"), Set.of(), "", false);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID('dbo.RLLopDot') AND name = 'DotID'
                """, Integer.class)).isZero();
    }

    void assertL1IndexesPreserveLegacyAndCanonicalGrants() {
        assertIndex(
                "phan_quyen_nguoi_dung", "ux_foundation_current_role",
                List.of("nguoi_dung_id ASC", "vai_tro_id ASC", "ma_phan_he ASC"), Set.of(),
                "hieu_luc_denISNULLANDdon_vi_idISNULL", true);
        assertIndex(
                "phan_quyen_nguoi_dung", "UX_pqnd_user_module_indefinite",
                List.of("nguoi_dung_id ASC", "ma_phan_he ASC"), Set.of(),
                "la_grant_chuan=1ANDhieu_luc_denISNULL", true);
        assertIndex(
                "phan_quyen_nguoi_dung", "IX_pqnd_user_lookup",
                List.of("nguoi_dung_id ASC", "ma_phan_he ASC", "hieu_luc_tu ASC", "hieu_luc_den ASC"),
                Set.of("id", "vai_tro_id", "rowversion", "la_grant_chuan"), "", false);
        assertIndex(
                "phan_quyen_nguoi_dung", "IX_pqnd_admin_ctsv_active",
                List.of("vai_tro_id ASC", "hieu_luc_tu ASC", "nguoi_dung_id ASC"), Set.of(),
                "ma_phan_he=N'CTSV'ANDhieu_luc_denISNULLANDla_grant_chuan=1", false);
        assertIndex(
                "nhat_ky_phan_quyen", "IX_nkpq_created",
                List.of("created_at DESC", "id DESC"), Set.of(), "", false);
        assertIndex(
                "nhat_ky_phan_quyen", "IX_nkpq_target",
                List.of("target_type ASC", "target_id ASC", "created_at DESC"), Set.of(), "", false);
        assertIndex(
                "phan_quyen_nguoi_dung_tu_choi", "PK_pqnd_tu_choi",
                List.of("grant_id ASC", "quyen_id ASC"), Set.of(), "", true);
        assertThat(jdbc.queryForObject("""
                SELECT type FROM sys.indexes
                WHERE object_id = OBJECT_ID('dbo.phan_quyen_nguoi_dung_tu_choi') AND is_primary_key = 1
                """, Integer.class)).isEqualTo(1);
    }

    private void assertIndex(
            String table, String name, List<String> expectedKeys,
            Set<String> expectedIncludes, String expectedFilter, boolean expectedUnique) {
        var columns = jdbc.queryForList("""
                SELECT c.name, ic.key_ordinal, ic.is_descending_key, ic.is_included_column
                FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ?
                ORDER BY ic.key_ordinal
                """, "dbo." + table, name);
        var keys = columns.stream()
                .filter(column -> ((Number) column.get("key_ordinal")).intValue() > 0)
                .map(column -> column.get("name")
                        + (Boolean.TRUE.equals(column.get("is_descending_key")) ? " DESC" : " ASC"))
                .toList();
        var includes = columns.stream()
                .filter(column -> Boolean.TRUE.equals(column.get("is_included_column")))
                .map(column -> column.get("name").toString())
                .toList();

        assertThat(keys).as(name + " keys").isEqualTo(expectedKeys);
        assertThat(includes).as(name + " INCLUDE").containsExactlyInAnyOrderElementsOf(expectedIncludes);

        var metadata = jdbc.queryForMap("""
                SELECT filter_definition, is_unique, is_disabled FROM sys.indexes
                WHERE object_id = OBJECT_ID(?) AND name = ?
                """, "dbo." + table, name);
        assertThat(metadata.get("is_unique")).isEqualTo(expectedUnique);
        assertThat(metadata.get("is_disabled")).isEqualTo(false);
        String normalizedFilter = Objects.toString(metadata.get("filter_definition"), "")
                .replaceAll("[\\s\\[\\]()]", "");
        assertThat(normalizedFilter).as(name + " filter").isEqualTo(expectedFilter);
    }

    void assertCeilingAndTemplateKeys() {
        assertThat(keyColumns("vai_tro_tran_quyen", "PK_vai_tro_tran_quyen"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung");
        assertThat(keyColumns("vai_tro_tran_quyen", "UQ_vttq_scope"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung", "pham_vi_yeu_cau");
        assertThat(keyColumns("vai_tro_quyen", "PK_vai_tro_quyen"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung", "pham_vi_yeu_cau");
        assertThat(jdbc.queryForList("""
                SELECT COL_NAME(f.parent_object_id, f.parent_column_id) + N'='
                       + COL_NAME(f.referenced_object_id, f.referenced_column_id)
                FROM sys.foreign_key_columns f
                WHERE constraint_object_id = OBJECT_ID('dbo.FK_vtq_ceiling')
                ORDER BY constraint_column_id
                """, String.class))
                .containsExactly(
                        "vai_tro_id=vai_tro_id", "quyen_id=quyen_id",
                        "ma_phan_he_ap_dung=ma_phan_he_ap_dung", "pham_vi_yeu_cau=pham_vi_yeu_cau");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.foreign_keys
                WHERE name IN ('FK_vtq_ceiling', 'FK_pqndtc_grant', 'FK_pqndtc_permission',
                               'FK_pqndtc_actor', 'FK_nkpq_actor', 'FK_authz_receipt_actor')
                  AND (delete_referential_action <> 0 OR update_referential_action <> 0
                       OR is_not_trusted = 1 OR is_disabled = 1)
                """, Integer.class)).isZero();
    }

    private List<String> keyColumns(String table, String key) {
        return jdbc.queryForList("""
                SELECT c.name FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ? AND ic.key_ordinal > 0
                ORDER BY ic.key_ordinal
                """, String.class, "dbo." + table, key);
    }

    void assertEntityColumnsMatchPhysicalSchema() {
        for (Class<?> entityType : List.of(NguoiDung.class, VaiTro.class, PhanQuyenNguoiDung.class)) {
            String table = entityType.getAnnotation(Table.class).name();
            var columns = jdbc.queryForList("""
                    SELECT name, is_nullable, max_length, is_identity, system_type_id
                    FROM sys.columns WHERE object_id = OBJECT_ID(?)
                    """, "dbo." + table);
            var mappedColumns = new HashSet<String>();

            for (var field : entityType.getDeclaredFields()) {
                var column = field.getAnnotation(Column.class);
                if (column == null) {
                    continue;
                }

                mappedColumns.add(column.name());
                var actual = columns.stream()
                        .filter(metadata -> column.name().equals(metadata.get("name")))
                        .findFirst()
                        .orElseThrow();
                assertThat(actual.get("is_nullable"))
                        .as(table + "." + column.name())
                        .isEqualTo(column.nullable());
                assertThat(actual.get("is_identity"))
                        .isEqualTo(field.isAnnotationPresent(GeneratedValue.class));
                if (field.getType() == String.class && !column.columnDefinition().contains("(max)")) {
                    assertThat(((Number) actual.get("max_length")).intValue()).isEqualTo(column.length() * 2);
                }
                if (column.columnDefinition().equals("rowversion")) {
                    assertThat(((Number) actual.get("max_length")).intValue()).isEqualTo(8);
                    assertThat(((Number) actual.get("system_type_id")).intValue()).isEqualTo(189);
                }
            }

            assertThat(mappedColumns).containsExactlyInAnyOrderElementsOf(
                    columns.stream().map(column -> column.get("name").toString()).toList());
        }
    }

    void assertHibernateValidationAndLegacyJpaRollback() throws Exception {
        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(source);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        // Match DrlConfiguration's production metadata strategy as well as its naming strategy.
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();

        try (var entityManager = Objects.requireNonNull(factoryBean.getObject()).createEntityManager()) {
            assertThat(factoryBean.getObject().getMetamodel().getEntities()).isNotEmpty();
            String email = "SYNTHETIC-JPA-AUTHZ-" + UUID.randomUUID() + "@example.invalid";
            entityManager.getTransaction().begin();
            try {
                var user = new NguoiDung();
                user.setDiaChiEmail(email);
                entityManager.persist(user);

                var role = new VaiTro();
                role.setMa("SYNTHETIC-" + UUID.randomUUID());
                entityManager.persist(role);

                var grant = new PhanQuyenNguoiDung();
                grant.setNguoiDungId(user.getId());
                grant.setVaiTroId(role.getId());
                entityManager.persist(grant);

                entityManager.flush();
                entityManager.refresh(user);
                entityManager.refresh(role);
                entityManager.refresh(grant);
                assertThat(user.getAuthzVersion()).isZero();
                assertThat(user.getPhienBan()).hasSize(8);
                assertThat(role.getRowversion()).hasSize(8);
                assertThat(grant.getRowversion()).hasSize(8);
                assertThat(grant.isLaGrantChuan()).isFalse();
                assertThat(grant.getMaPhanHe()).isNull();
                assertThat(grant.getHieuLucTu()).isNull();
                assertThat(grant.getBaoGomDonViCon()).isNull();

                byte[] previousVersion = role.getRowversion();
                role.setMoTa("SYNTHETIC legacy update");
                entityManager.flush();
                entityManager.refresh(role);
                assertThat(role.getRowversion()).isNotEqualTo(previousVersion);

                entityManager.unwrap(Session.class).doWork(connection -> {
                    try (var statement = connection.prepareStatement(
                            "UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?")) {
                        statement.setLong(1, user.getId());
                        statement.executeUpdate();
                    }
                });
                entityManager.refresh(user);
                assertThat(user.getAuthzVersion()).isEqualTo(1L);
            } finally {
                entityManager.getTransaction().rollback();
            }

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nguoi_dung WHERE dia_chi_email = ?", Integer.class, email))
                    .isZero();
        } finally {
            factoryBean.destroy();
        }
    }

    void assertUpgradeTargetMarker() throws Exception {
        var upgradeSql = new JdbcTemplate(AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE));
        assertThat(upgradeSql.queryForObject("""
                SELECT COUNT(*) FROM sys.extended_properties
                WHERE class = 0 AND name = 'authz_test_owner'
                  AND CONVERT(nvarchar(128), value) = 'ctsv-authz-upgrade-test'
                """, Integer.class)).isEqualTo(1);
    }
}
