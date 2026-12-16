package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.MucIi;
import static org.assertj.core.api.Assertions.*;

/** Opt-in HTTPS/Auth/Foundation/JPA/SQL Server acceptance on an explicitly owned synthetic DB.
 * Does not create/migrate/reset/provision. Commits one faculty draft and append-only audit.
 * No DB has been authorized for BCK-01 yet; this suite is compiled, not executed by unit runs.
 */
@EnabledIfSystemProperty(named="shcn.bck01.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,BaoCaoKhoaHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=false","ctsv.files.enabled=false","server.address=127.0.0.1"})
class BaoCaoKhoaHttpIT {
    static final BaoCaoKhoaTestKeys KEYS=new BaoCaoKhoaTestKeys();
    static final AtomicBoolean FAIL_AUDIT=new AtomicBoolean();
    static String required(String key) {
        String value=System.getenv("SHCN_BCK01_TEST_"+key);
        if(value==null || value.isBlank()) throw new IllegalStateException("Explicit BCK01 fixture variable required: "+key);
        return value;
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SOURCE"));
    }
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource bck01Source() {
            String name=required("DATABASE"),port=System.getenv("P00_SQL_PORT");
            if(!Boolean.getBoolean("shcn.bck01.test.enabled") || !name.matches("ctsv_shcn_bck01_test_[A-Za-z0-9_]+")
                || port==null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port)>65535)
                throw new IllegalStateException("Explicit BCK01 test DB/port required; DEV forbidden");
            var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
            var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);
            var jdbc=new JdbcTemplate(ds);var metadata=jdbc.queryForMap("""
                SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
                CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,
                (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_bck01_owner') marker
                FROM sys.databases WHERE database_id=DB_ID()
                """);
            assertThat(metadata).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1)
                .containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-BCK-01");
            var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) {
            return new JdbcTemplate(ds) {
                @Override public int update(String sql,Object...args) {
                    int changed=super.update(sql,args);
                    if(sql.contains("INSERT dbo.nhat_ky_thao_tac") && sql.contains("shcn_bao_cao_khoa") && FAIL_AUDIT.compareAndSet(true,false))
                        throw new IllegalStateException("BCK01 synthetic audit fault");
                    return changed;
                }
            };
        }
    }
    @Autowired JdbcTemplate jdbc;@Autowired PlatformTransactionManager transactions;@LocalServerPort int port;
    final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
    HttpClient client;long dot,report;String faculty;
    @BeforeAll void fixture() {
        dot=Long.parseLong(required("DOT"));faculty=required("FACULTY");
        assertThat(dot).isPositive();assertThat(faculty).matches("[A-Za-z0-9_.-]{1,32}");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("DA_PHAT_HANH");
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_bao_cao_khoa WHERE ma_dot=? AND ma_khoa=?",Long.class,dot,faculty)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND ma_khoa=?",Long.class,dot,faculty)).isPositive();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop l LEFT JOIN shcn.shcn_bien_ban_lop b ON b.ma_lich_hop=l.id WHERE l.ma_dot=? AND l.ma_khoa=? AND (b.id IS NULL OR b.trang_thai<>'HOAN_TAT')",Long.class,dot,faculty)).isZero();
        assertThat(originalsFingerprint()).isNotEmpty();client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(5)).build();
    }
    String token(String alias) {
        return tokens.computeIfAbsent(alias,key->{
            var account=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",required(key));
            return KEYS.token(UUID.fromString(account.get("ID").toString()),((Number)account.get("PhienBanToken")).longValue());
        });
    }
    String round(long id) { return "/api/shcn/dot-sinh-hoat/"+id+"/bao-cao-khoa"; }
    String detail(long id) { return "/api/shcn/bao-cao-khoa/"+id; }
    record Reply(int status,JsonNode body) {}
    Reply call(String method,String path,String bearer,JsonNode body) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(45)).header("X-CSRF-Protection","1");
        if(bearer!=null) b.header("Authorization","Bearer "+bearer);if(body!=null) b.header("Content-Type","application/json");
        var response=client.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        return new Reply(response.statusCode(),json.readTree(response.body()));
    }
    JsonNode getReport() throws Exception {
        var result=call("GET",round(dot)+"?maKhoa="+faculty,token("SECRETARY"),null);assertThat(result.status()).isEqualTo(200);return result.body();
    }
    ObjectNode command(JsonNode current,String value) {
        var n=json.createObjectNode().put("version",current.path("version").asText());
        n.set("mucIiNoiDung",json.valueToTree(new MucIi(value,null,"",null,null,"Kết luận synthetic")));return n;
    }
    ObjectNode selection(JsonNode current,String recommendation,boolean selected) {
        var n=json.createObjectNode().put("version",current.path("version").asText());
        n.putArray("items").addObject().put("kienNghiId",recommendation).put("duocChonGuiCtsv",selected);return n;
    }
    List<Map<String,Object>> originalsFingerprint() {
        return jdbc.queryForList("SELECT id,ma_dot,ma_khoa,ma_bien_ban,noi_dung,loai_nguoi_de_xuat,ngay_tao FROM shcn.shcn_kien_nghi WHERE ma_dot=? AND ma_khoa=? AND loai_ban_ghi='GOC' ORDER BY id",dot,faculty);
    }
    List<Map<String,Object>> minutesFingerprint() {
        return jdbc.queryForList("SELECT id,noi_dung,thong_tin_chot,CONVERT(varchar(18),phien_ban_ghi,1) version FROM shcn.shcn_bien_ban_lop WHERE ma_dot=? AND ma_khoa=? ORDER BY id",dot,faculty);
    }
    long audits() { return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'shcn_bao_cao_khoa' AND doi_tuong_id=?",Long.class,Long.toString(report)); }
    @Test void BCK01_HTTP_01_readOnlyProgressAndSecurity() throws Exception {
        assertThat(call("GET",round(dot)+"/tien-do?maKhoa="+faculty,null,null).status()).isEqualTo(401);
        assertThat(call("GET",round(dot)+"/tien-do?maKhoa="+faculty,token("DENIED"),null).status()).isEqualTo(403);
        assertThat(call("GET",round(dot)+"/tien-do?maKhoa="+faculty,token("OTHER_FACULTY"),null).status()).isEqualTo(404);
        var progress=call("GET",round(dot)+"/tien-do?maKhoa="+faculty,token("SECRETARY"),null);
        assertThat(progress.status()).isEqualTo(200);assertThat(progress.body().path("duDieuKienLapBaoCao").asBoolean()).isTrue();
        assertThat(call("GET",round(dot)+"?maKhoa="+faculty,token("SECRETARY"),null).status()).isEqualTo(404);
    }
    @Test void BCK01_HTTP_02_incompleteAndEmptyFacultyCannotCreate() throws Exception {
        for(String variable:List.of("INCOMPLETE_DOT","EMPTY_DOT")) {
            long id=Long.parseLong(required(variable));var result=call("POST",round(id),token("SECRETARY"),json.createObjectNode().put("maKhoa",faculty));
            assertThat(result.status()).isEqualTo(409);assertThat(result.body().path("code").asText()).isEqualTo("SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN");
            assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_bao_cao_khoa WHERE ma_dot=? AND ma_khoa=?",Long.class,id,faculty)).isZero();
        }
    }
    @Test void BCK01_HTTP_03_concurrentCreateHasExactlyOneSnapshotAndOneDraft() throws Exception {
        var original=originalsFingerprint();var minutes=minutesFingerprint();String bearer=token("SECRETARY");var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var tasks=new ArrayList<Future<Reply>>();for(int i=0;i<2;i++) tasks.add(pool.submit(()->{gate.await();return call("POST",round(dot),bearer,json.createObjectNode().put("maKhoa",faculty));}));
            gate.countDown();assertThat(List.of(tasks.get(0).get().status(),tasks.get(1).get().status())).containsExactlyInAnyOrder(201,409);
        } finally {pool.shutdownNow();}
        var current=getReport();report=Long.parseLong(current.path("id").asText());
        assertThat(current.path("maTruongKhoa").isNull()).isTrue();assertThat(current.path("trangThai").asText()).isEqualTo("DANG_SOAN");
        var count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND ma_khoa=?",Long.class,dot,faculty);
        assertThat(current.at("/mucITongHop/tongSoLop").asLong()).isEqualTo(count);assertThat(current.at("/mucITongHop/danhSachLop")).hasSize(count.intValue());
        var totals=jdbc.queryForMap("SELECT SUM(CONVERT(bigint,tong_so_sv)) total,SUM(CONVERT(bigint,so_sv_co_mat)) present,SUM(CONVERT(bigint,so_sv_vang_mat)) absent FROM shcn.shcn_bien_ban_lop WHERE ma_dot=? AND ma_khoa=? AND trang_thai='HOAN_TAT'",dot,faculty);
        assertThat(current.at("/mucITongHop/tongSoSv").asLong()).isEqualTo(((Number)totals.get("total")).longValue());
        assertThat(current.at("/mucITongHop/tongSoSvCoMat").asLong()).isEqualTo(((Number)totals.get("present")).longValue());
        assertThat(current.at("/mucITongHop/tongSoSvVangMat").asLong()).isEqualTo(((Number)totals.get("absent")).longValue());
        var sourceRows=jdbc.queryForList("SELECT b.id,l.ma_lop,l.hinh_thuc,l.ma_phong,JSON_VALUE(b.thong_tin_chot,'$.tenLop') class_name,JSON_VALUE(b.thong_tin_chot,'$.tenGiaoVien') teacher_name,b.ma_ho_so_tai_lieu FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_bien_ban_lop b ON b.ma_lich_hop=l.id WHERE l.ma_dot=? AND l.ma_khoa=? ORDER BY l.ma_lop COLLATE Latin1_General_100_BIN2,l.id",dot,faculty);
        for(int i=0;i<sourceRows.size();i++) {
            var source=sourceRows.get(i);var actual=current.at("/mucITongHop/danhSachLop").get(i);
            assertThat(actual.path("bienBanId").asText()).isEqualTo(source.get("id").toString());
            assertThat(actual.path("tt").asInt()).isEqualTo(i+1);assertThat(actual.path("tenLop").asText()).isEqualTo(source.get("class_name"));
            assertThat(actual.path("tenGiaoVien").asText()).isEqualTo(source.get("teacher_name"));
            assertThat(actual.path("ghiChu").asText()).isEqualTo("ONLINE".equals(source.get("hinh_thuc"))?"Trực tuyến / Ms Teams":source.get("ma_phong"));
        }
        assertThat(originalsFingerprint()).isEqualTo(original);assertThat(minutesFingerprint()).isEqualTo(minutes);assertThat(audits()).isEqualTo(1);
    }
    @Test void BCK01_HTTP_04_updateSixSectionsKeepsSnapshotAndChecksStaleVersion() throws Exception {
        var before=getReport();var input=command(before,"Đã thực hiện đầy đủ");var result=call("PUT",detail(report),token("SECRETARY"),input);
        assertThat(result.status()).isEqualTo(200);assertThat(result.body().path("version")).isNotEqualTo(before.path("version"));
        assertThat(result.body().path("mucITongHop")).isEqualTo(before.path("mucITongHop"));
        assertThat(getReport().path("mucIiNoiDung")).isEqualTo(input.path("mucIiNoiDung"));
        assertThat(call("PUT",detail(report),token("SECRETARY"),input).body().path("code").asText()).isEqualTo("VERSION_CONFLICT");
    }
    @Test void BCK01_HTTP_05_tickUntickPreservesEveryOriginalAndMinutes() throws Exception {
        var before=originalsFingerprint();var minutes=minutesFingerprint();String id=before.getFirst().get("id").toString();
        for(boolean selected:List.of(true,false)) {
            var current=getReport();var result=call("PATCH",detail(report)+"/kien-nghi",token("SECRETARY"),selection(current,id,selected));
            assertThat(result.status()).isEqualTo(200);assertThat(result.body().path("version")).isNotEqualTo(current.path("version"));
            assertThat(jdbc.queryForObject("SELECT duoc_chon_gui_ctsv FROM shcn.shcn_kien_nghi WHERE id=?",Boolean.class,Long.parseLong(id))).isEqualTo(selected);
            assertThat(getReport().path("mucITongHop")).isEqualTo(current.path("mucITongHop"));
            assertThat(getReport().path("mucIiNoiDung")).isEqualTo(current.path("mucIiNoiDung"));
        }
        assertThat(originalsFingerprint()).isEqualTo(before);assertThat(minutesFingerprint()).isEqualTo(minutes);
    }
    @Test void BCK01_HTTP_06_rolesScopeForeignBatchAndLockedReport() throws Exception {
        var current=getReport();
        for(String role:List.of("HEAD","SPECIALIST")) assertThat(call("PUT",detail(report),token(role),command(current,"cấm sửa")).status()).isEqualTo(403);
        assertThat(call("GET",round(dot)+"?maKhoa="+faculty,token("SPECIALIST"),null).status()).isEqualTo(404);
        assertThat(call("GET",detail(report)+"/kien-nghi",token("OTHER_FACULTY"),null).status()).isEqualTo(404);
        var input=selection(current,originalsFingerprint().getFirst().get("id").toString(),true);
        input.withArray("items").addObject().put("kienNghiId",required("FOREIGN_RECOMMENDATION")).put("duocChonGuiCtsv",true);
        long audit=audits();assertThat(call("PATCH",detail(report)+"/kien-nghi",token("SECRETARY"),input).status()).isEqualTo(404);
        assertThat(getReport()).isEqualTo(current);assertThat(audits()).isEqualTo(audit);
        long locked=Long.parseLong(required("LOCKED_REPORT"));
        assertThat(call("PUT",detail(locked),token("SECRETARY"),command(current,"cấm sửa")).body().path("code").asText()).isEqualTo("SHCN_BAO_CAO_KHOA_DA_KHOA");
        assertThat(call("PATCH",detail(locked)+"/kien-nghi",token("SECRETARY"),input).body().path("code").asText()).isEqualTo("SHCN_BAO_CAO_KHOA_DA_KHOA");
        long completed=Long.parseLong(required("COMPLETED_REPORT"));var done=jdbc.queryForMap("SELECT ma_dot,ma_khoa FROM shcn.shcn_bao_cao_khoa WHERE id=? AND trang_thai='HOAN_TAT_DA_GUI_CTSV'",completed);
        assertThat(call("GET",round(((Number)done.get("ma_dot")).longValue())+"?maKhoa="+done.get("ma_khoa"),token("SPECIALIST"),null).status()).isEqualTo(200);
    }
    @Test void BCK01_HTTP_07_auditFaultRollsBackRootAndSelection() throws Exception {
        var current=getReport();var before=jdbc.queryForList("SELECT id,duoc_chon_gui_ctsv,ma_nguoi_cap_nhat,ngay_cap_nhat,CONVERT(varchar(18),phien_ban_ghi,1) version FROM shcn.shcn_kien_nghi WHERE ma_dot=? AND ma_khoa=? ORDER BY id",dot,faculty);
        long audit=audits();String id=before.getFirst().get("id").toString();FAIL_AUDIT.set(true);
        try {assertThat(call("PATCH",detail(report)+"/kien-nghi",token("SECRETARY"),selection(current,id,true)).status()).isEqualTo(500);}
        finally {FAIL_AUDIT.set(false);}
        assertThat(getReport()).isEqualTo(current);assertThat(audits()).isEqualTo(audit);
        assertThat(jdbc.queryForList("SELECT id,duoc_chon_gui_ctsv,ma_nguoi_cap_nhat,ngay_cap_nhat,CONVERT(varchar(18),phien_ban_ghi,1) version FROM shcn.shcn_kien_nghi WHERE ma_dot=? AND ma_khoa=? ORDER BY id",dot,faculty)).isEqualTo(before);
    }
    @Test void BCK01_HTTP_08_databaseTriggersProtectLockedContentAndSelection() {
        long locked=Long.parseLong(required("LOCKED_REPORT"));var tx=new TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(s->{jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET muc_ii_noi_dung=N'{}' WHERE id=?",locked);s.setRollbackOnly();return null;})).isInstanceOf(org.springframework.dao.DataAccessException.class);
        var source=jdbc.queryForMap("SELECT TOP(1) k.id,k.noi_dung FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE b.id=? AND k.loai_ban_ghi='GOC' ORDER BY k.id",locked);
        long id=((Number)source.get("id")).longValue();
        assertThatThrownBy(()->tx.execute(s->{jdbc.update("UPDATE shcn.shcn_kien_nghi SET noi_dung=N'forbidden' WHERE id=?",id);s.setRollbackOnly();return null;})).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->tx.execute(s->{jdbc.update("UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1-duoc_chon_gui_ctsv WHERE id=?",id);s.setRollbackOnly();return null;})).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT noi_dung FROM shcn.shcn_kien_nghi WHERE id=?",String.class,id)).isEqualTo(source.get("noi_dung"));
    }
}
