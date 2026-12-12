package pbl6.ctsv.hocbong.kkht.dotxet;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;

/** Immutable V19/V41/V42 migration regression on isolated transaction-owned schemas.
 * The two historical cases below are retained verbatim. Current configured-group
 * SQL invariants and JPA roundtrip are tested in Nctdt07ScopeSchemaSqlIT and NhomPhamViSqlIT.
 * Old dbo scope1–3 Entity assertions are obsolete after the owner-approved V90/V93 transition.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhamViSchemaSqlIT {
    private DataSource source;
    private static final String MIGRATION = "db/migration/V41__hoc_bong_scope_formats.sql";
    @BeforeAll void setup()throws Exception {
        source=Boolean.getBoolean("hocbong.nctdt07.test.enabled")
            ? Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.FRESH,null):ScholarshipTestDatabase.migrate();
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
    private static JdbcTemplate jdbc(Connection connection) { return new JdbcTemplate(new SingleConnectionDataSource(connection,true)); }
}
