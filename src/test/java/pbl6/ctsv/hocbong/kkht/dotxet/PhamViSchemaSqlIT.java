package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import static org.assertj.core.api.Assertions.*;

/** HB04-013/038/057/058: guarded SQL Server, synthetic fixtures rolled back, no DEV writes.
 * Isolated-schema tests run the real V19/V41/V42 phamVi DDL, not a full fresh-database Flyway test.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhamViSchemaSqlIT {
    private DataSource source;
    private static final String MIGRATION = "db/migration/V41__hoc_bong_scope_formats.sql";

    @BeforeAll void migrateOnlyTheGuardedScholarshipDatabase() throws Exception {
        source = ScholarshipTestDatabase.migrate();
    }

    @Test void HB04_057_schemaHasTrustedFormatAndFoundationForeignKeys() throws Exception {
        try (var connection = source.getConnection()) {
            var jdbc = jdbc(connection);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.kkht_pham_vi_dot') AND name=N'dinh_dang_pham_vi' AND TYPE_NAME(user_type_id)='tinyint' AND is_nullable=0", Integer.class))
                    .as("T03.3c scope format column").isOne();
            for (String name : List.of("fk_kkht_nhom_pham_vi_scope_format", "fk_kkht_nhom_pham_vi_national_major", "fk_kkht_nhom_pham_vi_program")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE name=? AND is_disabled=0 AND is_not_trusted=0 AND delete_referential_action=0", Integer.class, name)).as(name).isOne();
            }
        }
    }
    @Test void programmeScopeHasIndependentMembershipRevision() throws Exception {
        try(var connection=source.getConnection()) {
            assertThat(jdbc(connection).queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.kkht_pham_vi_dot') AND name=N'phien_thanh_vien_nguon'",Integer.class))
                .as("format3 membership revision").isOne();
        }
    }

    @Test void HB04_058_twoProgramsInOneCohortAndNationalMajorRemainSeparate() throws Exception {
        fixture(f -> {
            long phamVi = f.phamVi(2);
            f.group2(phamVi, f.program1()); f.group2(phamVi, f.program2());
            assertThat(f.jdbc().queryForList("SELECT chuong_trinh_dao_tao_id FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=? ORDER BY chuong_trinh_dao_tao_id", Long.class, phamVi))
                    .containsExactly(f.program1(), f.program2());
            assertThat(f.jdbc().queryForList("SELECT nganh_noi_bo_id FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?", Long.class, phamVi)).containsOnlyNulls();
            rejected(2601, "uq_kkht_nhom_pham_vi_v2", () -> f.group2(phamVi, f.program1()));
        });
    }

    @Test void HB04_013_legacyDefaultsAndPairUniquenessRemainIntact() throws Exception {
        fixture(f -> {
            long phamVi = f.phamVi(1); long group = f.group1(phamVi);
            assertThat(f.jdbc().queryForObject("SELECT dinh_dang_pham_vi FROM dbo.kkht_pham_vi_dot WHERE id=?", Integer.class, phamVi)).isEqualTo(1);
            assertThat(f.jdbc().queryForObject("SELECT dinh_dang_pham_vi FROM dbo.kkht_nhom_pham_vi WHERE id=?", Integer.class, group)).isEqualTo(1);
            assertThat(f.jdbc().queryForObject("SELECT nganh_noi_bo_id FROM dbo.kkht_nhom_pham_vi WHERE id=?", Long.class, group)).isEqualTo(f.oldMajor());
            rejected(2601, "uq_kkht_nhom_pham_vi_v1", () -> f.group1(phamVi));
        });
    }

    @ParameterizedTest @ValueSource(strings = {
        "2,NULL,NULL,NULL", "2,NULL,1,NULL", "2,NULL,NULL,1", "2,1,1,1",
        "1,NULL,NULL,NULL", "1,1,1,NULL", "1,1,NULL,1", "3,NULL,NULL,NULL"
    })
    void HB04_058_rejectsMissingMixedOrUnknownGroupFormats(String values) throws Exception {
        fixture(f -> {
            long phamVi = f.phamVi(2);
            rejected(547, "ck_kkht_nhom_pham_vi_", () -> f.jdbc().update(
                    "INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,so_sv_nguon,dinh_dang_pham_vi,nganh_noi_bo_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id) VALUES(?,?,0," + values + ")", phamVi, f.cohort()));
        });
    }

    @ParameterizedTest @ValueSource(strings = {"scope-format", "national-major", "program", "old-major", "cohort", "scope", "count", "root-format"})
    void HB04_058_rejectsMismatchedParentAndBrokenReferences(String fault) throws Exception {
        fixture(f -> {
            long phamVi = f.phamVi(2);
            String sql; String constraint;
            switch (fault) {
                case "scope-format" -> { sql = "INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,so_sv_nguon) VALUES("+phamVi+","+f.cohort()+","+f.oldMajor()+",0)"; constraint = "fk_kkht_nhom_pham_vi_scope_format"; }
                case "national-major" -> { sql = f.insertGroup2(phamVi, -1, f.program1(), f.cohort(), 0); constraint = "fk_kkht_nhom_pham_vi_national_major"; }
                case "program" -> { sql = f.insertGroup2(phamVi, f.major(), -1, f.cohort(), 0); constraint = "fk_kkht_nhom_pham_vi_program"; }
                case "old-major" -> { sql = "INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,so_sv_nguon) VALUES("+f.phamVi(1)+","+f.cohort()+",-1,0)"; constraint = "fk_kkht_nhom_pham_vi_major"; }
                case "cohort" -> { sql = f.insertGroup2(phamVi, f.major(), f.program1(), -1, 0); constraint = "fk_kkht_nhom_pham_vi_cohort"; }
                case "scope" -> { sql = f.insertGroup2(-1, f.major(), f.program1(), f.cohort(), 0); constraint = "fk_kkht_nhom_pham_vi_scope"; }
                case "count" -> { sql = f.insertGroup2(phamVi, f.major(), f.program1(), f.cohort(), -1); constraint = "ck_kkht_nhom_pham_vi_count"; }
                case "root-format" -> { sql = f.insertScope(4); constraint = "ck_kkht_pham_vi_dot_format"; }
                default -> throw new AssertionError(fault);
            }
            rejected(547, constraint, () -> f.jdbc().update(sql));
        });
    }

    @ParameterizedTest @ValueSource(strings={"legacy1-cohort","legacy2-cohort","cohort3","start-null","start-code-null","start-code-invalid","type-invalid","start-fk","parent-format","membership3-null","membership2-present"})
    void programmeFormatEnforcesConditionalIdentityAndMembership(String fault) throws Exception {
        fixture(f->{
            String sql;String constraint="ck_kkht_nhom_pham_vi_identity";
            long phamVi=f.phamVi(3);
            switch(fault) {
                case "legacy1-cohort" -> sql="INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,nganh_noi_bo_id,so_sv_nguon) VALUES("+f.phamVi(1)+","+f.oldMajor()+",0)";
                case "legacy2-cohort" -> sql=f.insertGroup2(f.phamVi(2),f.major(),f.program1(),f.cohort(),0).replace(","+f.cohort()+","+f.major()+",",",NULL,"+f.major()+",");
                case "cohort3" -> sql=f.insertGroup3(phamVi,f.major(),f.program1(),f.startSemester(),"'2510'","N'CN'").replace(",NULL,",","+f.cohort()+",");
                case "start-null" -> sql=f.insertGroup3(phamVi,f.major(),f.program1(),null,"'2510'","NULL");
                case "start-code-null" -> sql=f.insertGroup3(phamVi,f.major(),f.program1(),f.startSemester(),"NULL","NULL");
                case "start-code-invalid" -> sql=f.insertGroup3(phamVi,f.major(),f.program1(),f.startSemester(),"'2511'","NULL");
                case "type-invalid" -> sql=f.insertGroup3(phamVi,f.major(),f.program1(),f.startSemester(),"'2510'","N'XX'");
                case "start-fk" -> {sql=f.insertGroup3(phamVi,f.major(),f.program1(),-1L,"'2510'","NULL");constraint="fk_kkht_nhom_pham_vi_programme_start";}
                case "parent-format" -> {sql=f.insertGroup3(f.phamVi(2),f.major(),f.program1(),f.startSemester(),"'2510'","NULL");constraint="fk_kkht_nhom_pham_vi_scope_format";}
                case "membership3-null" -> {sql=f.insertScope(3);constraint="ck_kkht_pham_vi_dot_membership";}
                case "membership2-present" -> {sql=f.insertScope(2).replace("dinh_dang_pham_vi)","dinh_dang_pham_vi,phien_thanh_vien_nguon)").replace(",2)",",2,'"+"B".repeat(43)+"')");constraint="ck_kkht_pham_vi_dot_membership";}
                default -> throw new AssertionError(fault);
            }
            String rejectedConstraint=constraint;
            rejected(547,rejectedConstraint,()->f.jdbc().update(sql));
        });
    }

    @Test void programmeIdentityIsUniqueAcrossDifferentNationalMajorMappings() throws Exception {
        fixture(f->{long phamVi=f.phamVi(3);
            f.jdbc().update(f.insertGroup3(phamVi,f.major(),f.program1(),f.startSemester(),"'2510'","NULL"));
            long other=insert(f.jdbc(),"nganh_quoc_gia","ma","?","SYN-HB05-"+UUID.randomUUID());
            rejected(2601,"uq_kkht_nhom_pham_vi_v3",()->f.jdbc().update(f.insertGroup3(phamVi,other,f.program1(),f.startSemester(),"'2510'","NULL")));
            assertThat(f.jdbc().queryForObject("SELECT khoa_hoc_id FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",Long.class,phamVi)).isNull();
        });
    }

    @ParameterizedTest @ValueSource(strings = {"scope-update", "scope-delete", "group-update", "group-delete"})
    void HB04_057_newFormatHistoryRemainsAppendOnly(String fault) throws Exception {
        fixture(f -> {
            boolean parent = fault.startsWith("scope");
            long phamVi = f.phamVi(2);
            // An unreferenced parent proves the append-only trigger itself rejects DELETE;
            // a referenced parent is rejected earlier by its FK (547), before AFTER triggers.
            long group = parent ? 0 : f.group2(phamVi, f.program1());
            String table = parent ? "kkht_pham_vi_dot" : "kkht_nhom_pham_vi";
            String sql = fault.endsWith("delete") ? "DELETE FROM dbo."+table+" WHERE id=?"
                    : "UPDATE dbo."+table+" SET "+(parent ? "cach_chon=N'all'" : "so_sv_nguon=8")+" WHERE id=?";
            rejected(parent ? 51920 : 51921, "append-only", () -> f.jdbc().update(sql, parent ? phamVi : group));
        });
    }

    @Test void HB04_013_058_hibernateValidatesAndRoundTripsBothFormatsWithUnicode() {
        var registry=new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.datasource",source)
                .applySetting("hibernate.hbm2ddl.auto","validate").build();
        try {
            try(var factory=new MetadataSources(registry).addAnnotatedClass(PhienPhamViDotXet.class)
                    .addAnnotatedClass(NhomPhamVi.class).buildMetadata().buildSessionFactory();
                var session=factory.openSession()) {
                var transaction=session.beginTransaction();
                try {
                    var f=session.doReturningWork(connection -> Fixture.create(jdbc(connection)));
                    for(byte format:new byte[]{1,2,3}) {
                        var phamVi=new PhienPhamViDotXet(); phamVi.setDotXetId(f.dotXet()); phamVi.setRevision((int)format);
                        if(format>=2) phamVi.setFormatVersion(format); // legacy default1 stays intact
                        if(format==3) phamVi.setMembershipRevision("B".repeat(43));
                        phamVi.setMode("groups"); phamVi.setCatalogRevision("A".repeat(43)); phamVi.setCreatedBy(f.actor());
                        phamVi.setCreatedAt(java.time.OffsetDateTime.parse("2094-01-01T00:00:00Z")); session.persist(phamVi);
                        var group=new NhomPhamVi(); group.setPhamViId(phamVi.getId()); if(format<3) group.setCohortId(f.cohort());
                        group.setStudentCount(17); group.setMajorCode("7480201"); group.setMajorName("Ngành được chụp");
                        if(format==1) group.setMajorId(f.oldMajor());
                        else {
                            group.setFormatVersion(format); group.setNationalMajorId(f.major()); group.setProgramId(f.program1());
                            group.setProgramCode("CTĐT-KS"); group.setProgramName("Chương trình Kỹ sư — tiếng Việt");
                            if(format==3) {group.setProgramType("KS");group.setProgramStartSemesterId(f.startSemester());group.setProgramStartSemesterCode("2510");}
                        }
                        session.persist(group); session.flush(); session.clear();
                        assertThat(session.find(PhienPhamViDotXet.class,phamVi.getId()).getFormatVersion()).isEqualTo(format);
                        var saved=session.find(NhomPhamVi.class,group.getId());
                        assertThat(saved.getFormatVersion()).isEqualTo(format);
                        assertThat(saved.getStudentCount()).isEqualTo(17);
                        assertThat(saved.getMajorName()).isEqualTo("Ngành được chụp");
                        if(format==1) {
                            assertThat(saved.getMajorId()).isEqualTo(f.oldMajor());
                            assertThat(saved.getNationalMajorId()).isNull(); assertThat(saved.getProgramId()).isNull();
                            assertThat(saved.getProgramCode()).isNull(); assertThat(saved.getProgramName()).isNull();
                        } else {
                            assertThat(saved.getMajorId()).isNull(); assertThat(saved.getNationalMajorId()).isEqualTo(f.major());
                            assertThat(saved.getProgramId()).isEqualTo(f.program1());
                            assertThat(saved.getProgramCode()).isEqualTo("CTĐT-KS");
                            assertThat(saved.getProgramName()).isEqualTo("Chương trình Kỹ sư — tiếng Việt");
                            if(format==3) {
                                assertThat(saved.getCohortId()).isNull();assertThat(saved.getProgramType()).isEqualTo("KS");
                                assertThat(saved.getProgramStartSemesterId()).isEqualTo(f.startSemester());
                                assertThat(saved.getProgramStartSemesterCode()).isEqualTo("2510");
                                assertThat(session.find(PhienPhamViDotXet.class,phamVi.getId()).getMembershipRevision()).isEqualTo("B".repeat(43));
                            }
                        }
                    }
                } finally { transaction.rollback(); }
            }
        } finally { StandardServiceRegistryBuilder.destroy(registry); }
    }

    @Test void HB04_038_failedUnitOfWorkRollsBackScopeAndGroups() throws Exception {
        var outside = new JdbcTemplate(source);
        long roots = outside.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot", Long.class);
        long groups = outside.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi", Long.class);
        assertThatThrownBy(() -> fixture(f -> {
            long phamVi=f.phamVi(2); f.group2(phamVi,f.program1());
            f.jdbc().update(f.insertGroup2(phamVi, f.major(), -1, f.cohort(), 0));
        })).hasStackTraceContaining("fk_kkht_nhom_pham_vi_program");
        assertThat(outside.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot", Long.class)).isEqualTo(roots);
        assertThat(outside.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi", Long.class)).isEqualTo(groups);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void HB04_057_realScopeDdlUpgradesEmptyAndLegacySchemasWithoutRewritingRows(boolean legacy) throws Exception {
        try (var connection=source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var jdbc=jdbc(connection);
                String schema="hb_scope_"+UUID.randomUUID().toString().replace("-", "");
                jdbc.execute("CREATE SCHEMA "+schema);
                for (String table:List.of("nguoi_dung","khoa_hoc","nganh_noi_bo","nganh_quoc_gia","chuong_trinh_dao_tao","hoc_ky")) {
                    jdbc.execute("CREATE TABLE "+schema+"."+table+"(id bigint NOT NULL PRIMARY KEY)");
                    jdbc.execute("INSERT "+schema+"."+table+" VALUES(1),(2)");
                }
                jdbc.execute("CREATE TABLE "+schema+".kkht_dot_xet(id bigint NOT NULL PRIMARY KEY,nguoi_tao_id bigint NOT NULL)");
                jdbc.execute("INSERT "+schema+".kkht_dot_xet VALUES(1,1)");
                script(jdbc, "db/migration/V19__hoc_bong_round_scope.sql", schema);
                java.util.Map<String,Object> scopeBefore=null, groupBefore=null, roundBefore=null;
                if(legacy) {
                    jdbc.execute("INSERT "+schema+".kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc) VALUES(1,7,N'groups','"+"A".repeat(43)+"',1,'2094-01-01T00:00:00+00:00')");
                    jdbc.execute("INSERT "+schema+".kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,ma_khoa_snapshot,ma_nganh_snapshot,ten_nganh_snapshot,so_sv_nguon) VALUES(1,1,1,N'Khóa cũ',N'OLD',N'Ngành nội bộ cũ',17)");
                    jdbc.execute("UPDATE "+schema+".kkht_dot_xet SET pham_vi_hien_tai_id=1,ma_lenh_khoi_tao='550e8400-e29b-41d4-a716-446655440000',bam_lenh_khoi_tao=HASHBYTES('SHA2_256','legacy') WHERE id=1");
                    scopeBefore=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_pham_vi_dot");
                    groupBefore=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_nhom_pham_vi");
                    roundBefore=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_dot_xet");
                }
                script(jdbc,MIGRATION,schema);
                if(legacy) {
                    assertThat(jdbc.queryForMap("SELECT * FROM "+schema+".kkht_pham_vi_dot")).containsAllEntriesOf(scopeBefore).containsEntry("dinh_dang_pham_vi",(short)1);
                    assertThat(jdbc.queryForMap("SELECT * FROM "+schema+".kkht_nhom_pham_vi")).containsAllEntriesOf(groupBefore).containsEntry("dinh_dang_pham_vi",(short)1).containsEntry("nganh_quoc_gia_id",null).containsEntry("chuong_trinh_dao_tao_id",null);
                    var roundAfter=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_dot_xet");
                    assertThat(roundAfter.get("bam_lenh_khoi_tao")).isEqualTo(roundBefore.get("bam_lenh_khoi_tao"));
                    roundAfter.remove("bam_lenh_khoi_tao"); roundBefore.remove("bam_lenh_khoi_tao");
                    assertThat(roundAfter).isEqualTo(roundBefore);
                }
                jdbc.execute("INSERT "+schema+".kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) VALUES(1,8,N'groups','"+"B".repeat(43)+"',1,'2094-01-01T00:00:00+00:00',2)");
                long phamVi=jdbc.queryForObject("SELECT id FROM "+schema+".kkht_pham_vi_dot WHERE phien_ban=8",Long.class);
                jdbc.execute("INSERT "+schema+".kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi) VALUES("+phamVi+",1,1,1,0,2),("+phamVi+",1,1,2,0,2)");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+schema+".kkht_nhom_pham_vi WHERE dinh_dang_pham_vi=2",Integer.class)).isEqualTo(2);
                var scopesBefore42=jdbc.queryForList("SELECT * FROM "+schema+".kkht_pham_vi_dot ORDER BY id");
                var groupsBefore42=jdbc.queryForList("SELECT * FROM "+schema+".kkht_nhom_pham_vi ORDER BY id");
                script(jdbc,"db/migration/V42__hoc_bong_programme_scope.sql",schema);
                var scopesAfter42=jdbc.queryForList("SELECT * FROM "+schema+".kkht_pham_vi_dot ORDER BY id");
                var groupsAfter42=jdbc.queryForList("SELECT * FROM "+schema+".kkht_nhom_pham_vi ORDER BY id");
                assertThat(scopesAfter42).hasSameSizeAs(scopesBefore42);
                assertThat(groupsAfter42).hasSameSizeAs(groupsBefore42);
                for(int i=0;i<scopesBefore42.size();i++) assertThat(scopesAfter42.get(i)).containsAllEntriesOf(scopesBefore42.get(i)).containsEntry("phien_thanh_vien_nguon",null);
                for(int i=0;i<groupsBefore42.size();i++) assertThat(groupsAfter42.get(i)).containsAllEntriesOf(groupsBefore42.get(i)).containsEntry("hoc_ky_bat_dau_ctdt_id",null);
                var roundAfter42=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_dot_xet");
                if(legacy) {
                    assertThat(roundAfter42.get("bam_lenh_khoi_tao")).isEqualTo(jdbc.queryForObject("SELECT HASHBYTES('SHA2_256','legacy')",byte[].class));
                    roundAfter42.remove("bam_lenh_khoi_tao");assertThat(roundAfter42).isEqualTo(roundBefore);
                }
                jdbc.execute("INSERT "+schema+".kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,phien_thanh_vien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) VALUES(1,9,N'groups','"+"A".repeat(43)+"','"+"B".repeat(43)+"',1,'2094-01-01T00:00:00+00:00',3)");
                long scope3=jdbc.queryForObject("SELECT id FROM "+schema+".kkht_pham_vi_dot WHERE phien_ban=9",Long.class);
                jdbc.execute("INSERT "+schema+".kkht_nhom_pham_vi(pham_vi_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi,hoc_ky_bat_dau_ctdt_id,ma_ky_bat_dau_ctdt_snapshot) VALUES("+scope3+",1,1,0,3,1,'2510')");
                assertThat(jdbc.queryForObject("SELECT khoa_hoc_id FROM "+schema+".kkht_nhom_pham_vi WHERE pham_vi_id=?",Long.class,scope3)).isNull();
            } finally { connection.rollback(); }
        }
    }

    private static void script(JdbcTemplate jdbc,String resource,String schema) throws Exception {
        try(var input=PhamViSchemaSqlIT.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            String sql=new String(input.readAllBytes(),StandardCharsets.UTF_8).replace("dbo.",schema+".");
            for(String batch:sql.split("(?im)^\\s*GO\\s*$")) if(!batch.isBlank()) jdbc.execute(batch);
        }
    }
    private void fixture(Consumer<Fixture> action) throws Exception {
        try(var connection=source.getConnection()) {
            connection.setAutoCommit(false);
            try { var jdbc=jdbc(connection); jdbc.execute("SET XACT_ABORT OFF"); action.accept(Fixture.create(jdbc)); }
            finally { connection.rollback(); }
        }
    }
    private static JdbcTemplate jdbc(Connection connection) { return new JdbcTemplate(new SingleConnectionDataSource(connection,true)); }
    private static long insert(JdbcTemplate jdbc,String table,String columns,String values,Object...args) {
        return jdbc.queryForObject("SET NOCOUNT ON; DECLARE @ids TABLE(id bigint); INSERT dbo."+table+"("+columns+") OUTPUT INSERTED.id INTO @ids VALUES("+values+"); SELECT id FROM @ids",Long.class,args);
    }
    private static void rejected(int code,String constraint,Runnable action) {
        assertThatThrownBy(action::run).satisfies(error -> {
            var cause=NestedExceptionUtils.getMostSpecificCause(error);
            assertThat(cause).isInstanceOf(SQLException.class);
            assertThat(((SQLException)cause).getErrorCode()).isEqualTo(code);
            assertThat(cause.getMessage()).contains(constraint);
        });
    }
    private record Fixture(JdbcTemplate jdbc,long dotXet,long actor,long cohort,long oldMajor,long major,long program1,long program2,long startSemester) {
        static Fixture create(JdbcTemplate jdbc) {
            String prefix="SYN-HB04C-"+UUID.randomUUID();
            long actor=insert(jdbc,"nguoi_dung","dia_chi_email,dang_hoat_dong","?,1",prefix+"@example.invalid");
            int year=5000+Math.floorMod(UUID.randomUUID().hashCode(),4000);
            long hocKy=insert(jdbc,"hb_hoc_ky","nam_hoc,thu_tu_ky,ngay_bat_dau,trang_thai","?,1,'2094-01-01',N'draft'",year+"-"+(year+1));
            long alias=insert(jdbc,"hb_anh_xa_ky_nguon","he_thong_nguon,loai_ma,ma_ky_nguon,hoc_ky_id,xac_nhan_boi,xac_nhan_luc","N'SYNTHETIC',N'T03.3c',?,?,?,'2094-01-01T00:00:00+00:00'",prefix,hocKy,actor);
            long dotXet=insert(jdbc,"kkht_dot_xet","hoc_ky_id,anh_xa_ky_nguon_id,so_dot,ten_dot,trang_thai,nguoi_tao_id","?,?,1,?,N'draft',?",hocKy,alias,prefix,actor);
            long cohort=insert(jdbc,"khoa_hoc","ma","?",prefix+"-K");
            long oldMajor=insert(jdbc,"nganh_noi_bo","ma","?",prefix+"-OLD");
            long major=insert(jdbc,"nganh_quoc_gia","ma","?",prefix+"-N");
            long p1=insert(jdbc,"chuong_trinh_dao_tao","ma,nganh_quoc_gia_id","?,?",prefix+"-P1",major);
            long p2=insert(jdbc,"chuong_trinh_dao_tao","ma,nganh_quoc_gia_id","?,?",prefix+"-P2",major);
            long start=insert(jdbc,"hoc_ky","ma,ten","?,?",prefix,prefix);
            return new Fixture(jdbc,dotXet,actor,cohort,oldMajor,major,p1,p2,start);
        }
        String insertScope(int format) {
            return "INSERT dbo.kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) VALUES("+dotXet+",99,N'groups','"+"A".repeat(43)+"',"+actor+",'2094-01-01T00:00:00+00:00',"+format+")";
        }
        long phamVi(int format) {
            int revision=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=?",Integer.class,dotXet);
            String columns="dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc";
            String values="?,?,N'groups',?,?, '2094-01-01T00:00:00+00:00'";
            if(format==3) {columns+=",phien_thanh_vien_nguon";values+=",'"+"B".repeat(43)+"'";}
            return insert(jdbc,"kkht_pham_vi_dot",columns+(format==1 ? "" : ",dinh_dang_pham_vi"),values+(format==1 ? "" : ","+format),dotXet,revision,"A".repeat(43),actor);
        }
        long group1(long phamVi) { return insert(jdbc,"kkht_nhom_pham_vi","pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,so_sv_nguon","?,?,?,17",phamVi,cohort,oldMajor); }
        long group2(long phamVi,long program) { return insert(jdbc,"kkht_nhom_pham_vi","pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi,ma_ctdt_snapshot,ten_ctdt_snapshot","?,?,?,?,0,2,N'CTĐT',N'Chương trình Kỹ sư'",phamVi,cohort,major,program); }
        String insertGroup2(long phamVi,long nationalMajor,long program,long cohortId,int count) {
            return "INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi) VALUES("+phamVi+","+cohortId+","+nationalMajor+","+program+","+count+",2)";
        }
        String insertGroup3(long phamVi,long nationalMajor,long program,Long start,String code,String type) {
            return "INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi,hoc_ky_bat_dau_ctdt_id,ma_ky_bat_dau_ctdt_snapshot,loai_ctdt_snapshot) VALUES("+phamVi+",NULL,"+nationalMajor+","+program+",0,3,"+(start==null?"NULL":start)+","+code+","+type+")";
        }
    }
}
