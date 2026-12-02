package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** Historical V59 -> V61 evidence stays separate from the real V65 -> V66 retirement and its revalidation. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzUpgradeIT {
    static final String EMAIL="SYNTHETIC-AUTHZ-UPGRADE-7@example.invalid";
    static final String UNIT="SYNTHETIC-AUTHZ-UPGRADE-7";
    static final Path EVIDENCE=Path.of("target/authz-upgrade-evidence.json");
    final ObjectMapper mapper=new ObjectMapper();
    DataSource source;
    JdbcTemplate sql;
    ObjectNode evidence;

    @BeforeAll void genuineUpgradeOrVerifyRecordedRun() throws Exception {
        source=AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
        sql=new JdbcTemplate(source);
        if (sql.queryForObject("SELECT COUNT(*) FROM sys.tables",Integer.class)==0) {
            assertThat(Files.exists(EVIDENCE)).as("Do not overwrite evidence of a different upgrade").isFalse();
            evidence=mapper.createObjectNode();
            evidence.put("database",AuthzTestDatabase.UPGRADE).put("initialTables",0).put("startedAt",Instant.now().toString());
            save();
            AuthzTestDatabase.migrateUpgrade("59");
            seedLegacyAt59();
            assertThat(version()).isEqualTo(59);
            var snapshot=evidence.putObject("legacyAt59");
            snapshots().forEach(snapshot::put);
            evidence.put("v59At",Instant.now().toString()); save();
        } else {
            assertThat(Files.isRegularFile(EVIDENCE)).as("Existing upgrade DB requires its original milestone evidence").isTrue();
            evidence=(ObjectNode)mapper.readTree(EVIDENCE.toFile());
            assertThat(evidence.path("database").asText()).isEqualTo(AuthzTestDatabase.UPGRADE);
            assertThat(evidence.has("legacyAt59")).as("Never infer a V59 baseline from a V60/V61 database").isTrue();
        }
        if (version()==59) {
            assertLegacyUnchanged();
            AuthzTestDatabase.migrateUpgrade("60");
            assertThat(version()).isEqualTo(60); assertLegacyUnchanged();
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan<>0",Integer.class)).isZero();
            evidence.put("v60At",Instant.now().toString()); save();
        }
        if (version()==60) {
            assertThat(evidence.has("v60At")).isTrue();
            AuthzTestDatabase.migrateUpgrade("61");
            assertThat(version()).isEqualTo(61); assertLegacyUnchanged();
            evidence.put("v61At",Instant.now().toString()); save();
            System.out.println("AUTHZ UPGRADE REAL: V59 + seven-migration legacy -> V60 -> V61; evidence="+EVIDENCE);
        } else {
            assertThat(version()).isBetween(61,66);
            assertThat(evidence.has("v61At")).isTrue();
            System.out.println("AUTHZ HISTORICAL REVALIDATION: original V59 -> V60 -> V61 evidence="+EVIDENCE+"; NOT a new historical upgrade");
        }
        assertLegacyUnchanged();
        upgradeLatestOrVerifyRecordedRun();
    }

    void upgradeLatestOrVerifyRecordedRun() throws Exception {
        if(version()<65) {
            AuthzTestDatabase.migrateUpgrade("65");
            assertThat(version()).isEqualTo(65);
            assertLegacyUnchanged();
            evidence.put("v65At",Instant.now().toString()); save();
        }
        if(version()==65) {
            var before=AuthzAuxPermissionRetirementIT.protectedData(sql);
            String guards=AuthzAuxPermissionRetirementIT.guardSnapshot(sql);
            long revision=sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.quyen",Integer.class)).isEqualTo(21);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen",Integer.class)).isEqualTo(26);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_quyen",Integer.class)).isEqualTo(26);
            var snapshot=evidence.putObject("retirementAt65");
            snapshot.put("catalogVersion",revision).put("permissions",21).put("ceilings",26).put("templates",26);
            var preserved=snapshot.putObject("protectedData"); before.forEach(preserved::put);
            snapshot.put("guardDefinitions",guards); save();

            AuthzTestDatabase.migrateUpgrade("66");

            assertThat(version()).isEqualTo(66);
            assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class)).isEqualTo(revision+1);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.quyen",Integer.class)).isEqualTo(19);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen",Integer.class)).isEqualTo(22);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_quyen",Integer.class)).isEqualTo(22);
            assertThat(AuthzAuxPermissionRetirementIT.protectedData(sql)).isEqualTo(before);
            assertThat(AuthzAuxPermissionRetirementIT.guardSnapshot(sql)).isEqualTo(guards);
            evidence.put("v66At",Instant.now().toString()); save();
            System.out.println("AUTHZ RETIREMENT REAL: V65 -> V66; original historical V59 -> V61 evidence retained="+EVIDENCE);
        } else {
            assertThat(version()).isEqualTo(66);
            assertThat(evidence.has("v66At") && evidence.has("retirementAt65")).as("Never infer a new V65 -> V66 upgrade from its completed database").isTrue();
            AuthzTestDatabase.migrateUpgrade("66");
            System.out.println("AUTHZ RETIREMENT REVALIDATION: recorded V65 -> V66; NOT a new upgrade; evidence="+EVIDENCE);
        }
        assertLegacyUnchanged();
        assertThat(AuthzAuxPermissionRetirementIT.guardSnapshot(sql)).isEqualTo(evidence.path("retirementAt65").path("guardDefinitions").asText());
        AuthzAuxPermissionRetirementIT.protectedData(sql).forEach((name,value) -> assertThat(value)
                .as("exact protected V65 data "+name).isEqualTo(evidence.path("retirementAt65").path("protectedData").path(name).asText()));
        assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class))
                .isEqualTo(evidence.path("retirementAt65").path("catalogVersion").asLong()+1);
    }

    void save() throws Exception { mapper.writerWithDefaultPrettyPrinter().writeValue(EVIDENCE.toFile(),evidence); }
    int version() { return sql.queryForObject("SELECT MAX(CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class); }

    void seedLegacyAt59() throws Exception {
        try (var c=source.getConnection()) {
            c.setAutoCommit(false);
            var j=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                long user=j.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT inserted.id VALUES (?,1)",Long.class,EMAIL);
                long unit=j.queryForObject("INSERT dbo.don_vi(ma) OUTPUT inserted.id VALUES (?)",Long.class,UNIT);
                j.update("INSERT dbo.can_bo(ma_cb,nguoi_dung_id) VALUES (?,?)",UNIT,user);
                // V7, V15, V16, V18, V25, V32: literal role/module provenance from each migration.
                String[][] grants={{"mghp_chuyen_vien","MGHP"},{"mghp_pho_phong","MGHP"},{"ctsv.roles.manage","CTSV"},
                        {"shcn_truong_khoa","SHCN"},{"shcn_giang_vien","SHCN"},{"hoc_bong_chuyen_vien","HOC_BONG"},
                        {"shcn_chuyen_vien","SHCN"},{"mghp_pho_hieu_truong","MGHP"},{"mghp_quan_tri_ky","MGHP"}};
                for (var g:grants)
                    j.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he) SELECT ?,id,? FROM dbo.vai_tro WHERE ma=?",user,g[1],g[0]);
                j.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao) SELECT ?,id,'SHCN',?,1,'2099-01-01',?,SYSUTCDATETIME() FROM dbo.vai_tro WHERE ma='shcn_truong_khoa'",user,unit,user);
                j.update("""
                    INSERT dbo.hb_nhat_ky(nguoi_dung_id,vai_tro_id,loai_doi_tuong,doi_tuong_id,pham_vi,hanh_dong,du_lieu_sau,ly_do,thoi_diem,correlation_id)
                    SELECT ?,id,'SYNTHETIC_AUTHZ_UPGRADE',1,'HOC_BONG','CREATE','{}','SYNTHETIC seven migration upgrade',SYSUTCDATETIME(),NEWID()
                    FROM dbo.vai_tro WHERE ma='hoc_bong_chuyen_vien'
                    """,user);
                assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",Integer.class,user)).isEqualTo(10);
                assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=? AND hieu_luc_tu IS NULL",Integer.class,user)).isEqualTo(9);
                assertAuthPermissionEdges(j);
                c.commit(); // Deliberate persistent upgrade baseline; append-only audit is retained.
            } catch (Throwable e) { c.rollback(); throw e; }
        }
    }

    Map<String,String> snapshots() {
        var result=new LinkedHashMap<String,String>();
        result.put("roles",json("SELECT id,ma,ten,mo_ta,dang_hoat_dong FROM dbo.vai_tro WHERE cach_gan IS NULL ORDER BY id",version()>=60));
        result.put("grants",json("SELECT id,nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id,thoi_diem_tao FROM dbo.phan_quyen_nguoi_dung ORDER BY id",true));
        result.put("hbAudit",json("SELECT * FROM dbo.hb_nhat_ky ORDER BY id",true));
        result.put("authRoles",json("SELECT * FROM dbo.VaiTro ORDER BY ID",true));
        result.put("authPermissions",json("SELECT * FROM dbo.ChucNang ORDER BY ID",true));
        result.put("authEdges",json("SELECT * FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID",true));
        result.put("authAudit",json("SELECT * FROM dbo.NhatKyAuth ORDER BY ID",true));
        return result;
    }

    String json(String query, boolean hasMetadata) {
        if (!hasMetadata) query=query.replace(" WHERE cach_gan IS NULL","");
        // SQL Server may return long FOR JSON output as multiple chunks.
        return String.join("",sql.queryForList(query+" FOR JSON PATH,INCLUDE_NULL_VALUES",String.class));
    }

    void assertLegacyUnchanged() {
        snapshots().forEach((name,value) -> assertThat(value).as("exact legacy snapshot "+name)
                .isEqualTo(evidence.path("legacyAt59").path(name).asText()));
    }

    void assertAuthPermissionEdges(JdbcTemplate j) {
        assertThat(j.queryForList("""
            SELECT r.MaVaiTro+':'+p.MaChucNang FROM dbo.VaiTro_ChucNang e JOIN dbo.VaiTro r ON r.ID=e.VaiTroID
            JOIN dbo.ChucNang p ON p.ID=e.ChucNangID WHERE p.MaChucNang LIKE 'shcn.%'
            """,String.class)).containsExactlyInAnyOrder(
                "shcn_truong_khoa:shcn.phanCongKhoa.read","shcn_truong_khoa:shcn.phanCongKhoa.prepare",
                "shcn_chuyen_vien:shcn.dot.read","shcn_chuyen_vien:shcn.dot.prepare","shcn_chuyen_vien:shcn.reference.read",
                "shcn_truong_khoa:shcn.phanCongKhoa.sign","shcn_truong_khoa:shcn.phanCongKhoa.submit");
    }

    @Test void allSevenLegacyMigrationsKeepExactPkFkPayloadAndAuthPermissions() {
        assertLegacyUnchanged(); assertAuthPermissionEdges(sql);
        assertThat(evidence.path("initialTables").asInt()).isZero();
        assertThat(evidence.has("v59At") && evidence.has("v60At") && evidence.has("v61At")).isTrue();
        assertThat(sql.queryForList("SELECT version FROM dbo.flyway_schema_history WHERE success=1 ORDER BY installed_rank",String.class))
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1,66).mapToObj(Integer::toString).toList());
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan=0",Integer.class)).isEqualTo(10);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan=1",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE don_vi_id IS NOT NULL AND bao_gom_don_vi_con=1",Integer.class)).isEqualTo(1);
    }

    @Test void upgradedSchemaPassesSameHibernateValidationAndLegacyJpaRollback() throws Exception {
        var validation=new AuthzM1SchemaIT(); validation.source=source; validation.jdbc=sql;
        validation.hibernateValidatesCtsvAndLegacyWritesStillUseDatabaseDefaultsAndRollback();
        validation.affectedEntityColumnsMatchPhysicalNullabilityWidthAndIdentity();
        validation.l1IndexesPreserveLegacyUniqueAndCanonicalPredicate();
    }

    @Test void newCanonicalGrantCoexistsWithLegacyGlobalAndScopedAndRollsBack() throws Exception {
        try (var c=source.getConnection()) {
            c.setAutoCommit(false); var j=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                long user=j.queryForObject("SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK,HOLDLOCK) WHERE dia_chi_email=?",Long.class,EMAIL);
                j.update("""
                    INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao,bao_gom_don_vi_con,la_grant_chuan)
                    SELECT ?,id,'SHCN','2099-01-01',?,SYSUTCDATETIME(),0,1 FROM dbo.vai_tro WHERE ma='cv_ctsv'
                    """,user,user);
                assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",Integer.class,user)).isEqualTo(11);
                assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=? AND la_grant_chuan=1",Integer.class,user)).isEqualTo(1);
            } finally { c.rollback(); }
        }
        assertLegacyUnchanged();
    }
}
