package pbl6.ctsv.shcn.bienbanlop;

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
import static org.assertj.core.api.Assertions.*;

/** Opt-in real HTTPS/Auth/Foundation/JPA/SQL acceptance. No create/migrate/reset/provision.
 * Requires an explicitly owned disposable DB and synthetic role/handover fixtures. Never DEV.
 * Commits one draft and append-only audits in that test DB; do not reuse user-owned schedules.
 */
@EnabledIfSystemProperty(named="shcn.bb01.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,BienBanLopHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=false","ctsv.files.enabled=false","server.address=127.0.0.1"})
class BienBanLopHttpIT {
    static final BienBanLopTestKeys KEYS=new BienBanLopTestKeys();
    static final AtomicBoolean FAIL_AUDIT=new AtomicBoolean();
    static String required(String key) { String s=System.getenv("SHCN_BB01_TEST_"+key);if(s==null || s.isBlank()) throw new IllegalStateException("Explicit BB01 fixture variable required: "+key);return s; }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) { KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SOURCE")); }
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource bb01Source() {
            String name=required("DATABASE"),port=System.getenv("P00_SQL_PORT");
            if(!Boolean.getBoolean("shcn.bb01.test.enabled") || !name.matches("ctsv_shcn_bb01_test_[A-Za-z0-9_]+") || port==null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port)>65535) throw new IllegalStateException("Explicit BB01 test DB/port required; DEV forbidden");
            var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
            var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);
            var j=new JdbcTemplate(ds);var meta=j.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_bb01_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
            assertThat(meta).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-BB-01");
            var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds) {
            @Override public int update(String sql,Object...args) { int changed=super.update(sql,args);if(sql.contains("INSERT dbo.nhat_ky_thao_tac") && sql.contains("shcn_bien_ban_lop") && FAIL_AUDIT.compareAndSet(true,false)) throw new IllegalStateException("BB01 synthetic audit fault");return changed; }
        }; }
    }
    @Autowired JdbcTemplate jdbc;@Autowired PlatformTransactionManager transactions;@LocalServerPort int port;
    HttpClient client;long schedule;final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
    @BeforeAll void fixture() {
        schedule=Long.parseLong(required("SCHEDULE"));assertThat(schedule).isPositive();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?",Long.class,schedule)).isZero();
        assertThat(jdbc.queryForObject("SELECT d.trang_thai FROM shcn.shcn_dot_sinh_hoat d JOIN shcn.shcn_lich_hop_lop l ON l.ma_dot=d.id WHERE l.id=?",String.class,schedule)).isEqualTo("DA_PHAT_HANH");
        client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(5)).build();
    }
    String token(String alias) { return tokens.computeIfAbsent(alias,key->{var a=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",required(key));return KEYS.token(UUID.fromString(a.get("ID").toString()),((Number)a.get("PhienBanToken")).longValue());}); }
    String path(long id) { return "/api/shcn/bien-ban-lop/theo-lich/"+id; }
    record Reply(int status,JsonNode body) {}
    Reply call(String method,String path,String bearer,JsonNode body) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(40)).header("X-CSRF-Protection","1");
        if(bearer!=null)b.header("Authorization","Bearer "+bearer);if(body!=null)b.header("Content-Type","application/json");
        var r=client.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(r.headers().firstValue("Cache-Control").orElse("")).contains("no-store");return new Reply(r.statusCode(),json.readTree(r.body()));
    }
    ObjectNode command(String version) {
        var n=json.createObjectNode().put("version",version).put("tongSoSv",40).put("soSvCoMat",38).put("soSvVangMat",2);
        n.putObject("noiDung").putObject("TRIEN_KHAI").put("NOI_DUNG","BB01 synthetic draft");
        n.putArray("kienNghiSinhVien").addObject().putNull("id").put("noiDung","BB01 SV");n.putArray("kienNghiGvcn").addObject().putNull("id").put("noiDung","BB01 GV");return n;
    }
    JsonNode detail() throws Exception { var r=call("GET",path(schedule),token("PRESIDENT"),null);assertThat(r.status()).isEqualTo(200);return r.body(); }
    ObjectNode savedCommand(JsonNode d) { var n=command(d.path("version").asText());n.set("kienNghiSinhVien",d.path("kienNghiSinhVien").deepCopy());n.set("kienNghiGvcn",d.path("kienNghiGvcn").deepCopy());return n; }
    Map<String,Object> fingerprint() { return jdbc.queryForMap("SELECT (SELECT SUM(CONVERT(bigint,phien_ban_ghi)) FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?) root_version,(SELECT COUNT_BIG(*) FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bien_ban_lop b ON b.id=k.ma_bien_ban WHERE b.ma_lich_hop=?) recommendations,(SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'shcn_bien_ban_lop' AND doi_tuong_id=(SELECT CONVERT(nvarchar(128),id) FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?)) audits",schedule,schedule,schedule); }
    @Test void BB01_HTTP_01_authAndGetWithoutWrite() throws Exception { assertThat(call("GET",path(schedule),null,null).status()).isEqualTo(401);var d=detail();assertThat(d.path("id").isNull()).isTrue();for(String role:List.of("STUDENT","DENIED"))assertThat(call("GET",path(schedule),token(role),null).status()).isEqualTo(403);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?",Long.class,schedule)).isZero(); }
    @Test void BB01_HTTP_02_raceCreatesExactlyOneDraftAndBothOriginalTypes() throws Exception {
        String bearer=token("PRESIDENT");var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try { var tasks=new ArrayList<Future<Reply>>();for(int i=0;i<2;i++)tasks.add(pool.submit(()->{gate.await();return call("PUT",path(schedule),bearer,command(null));}));gate.countDown();assertThat(List.of(tasks.get(0).get().status(),tasks.get(1).get().status())).containsExactlyInAnyOrder(200,409); }
        finally { pool.shutdownNow(); }
        var d=detail();assertThat(d.path("kienNghiSinhVien")).hasSize(1);assertThat(d.path("kienNghiGvcn")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?",Long.class,schedule)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_kien_nghi WHERE ma_bien_ban=? AND loai_ban_ghi='GOC' AND duoc_chon_gui_ctsv=0 AND trang_thai_phan_loai='CHUA_PHAN_LOAI'",Long.class,Long.parseLong(d.path("id").asText()))).isEqualTo(2);
    }
    @Test void BB01_HTTP_03_readersScopeAndRule9() throws Exception {
        for(String role:List.of("OLD_GVCN","NEW_GVCN","FACULTY_SECRETARY","FACULTY_HEAD","SPECIALIST"))assertThat(call("GET",path(schedule),token(role),null).status()).isEqualTo(200);
        for(String role:List.of("OTHER_PRESIDENT","OTHER_GVCN","OTHER_FACULTY"))assertThat(call("GET",path(schedule),token(role),null).status()).isEqualTo(404);
        var old=call("GET",path(schedule),token("OLD_GVCN"),null).body();var handover=call("GET",path(schedule),token("NEW_GVCN"),null).body();
        assertThat(old.path("loaiHienThiGvcn").asText()).isEqualTo("LICH_SU_DA_PHU_TRACH");assertThat(handover.path("cheDoBanGiao").asBoolean()).isTrue();assertThat(handover.path("thongTinChot").path("tenGiaoVien")).isEqualTo(old.path("thongTinChot").path("tenGiaoVien"));
        for(String role:List.of("OLD_GVCN","NEW_GVCN","FACULTY_SECRETARY","SPECIALIST"))assertThat(call("PUT",path(schedule),token(role),command(null)).status()).isEqualTo(403);
    }
    @Test void BB01_HTTP_04_syncRetainsEditsAndDeletesOriginalIdsAndRejectsStaleVersion() throws Exception {
        var before=detail();var n=savedCommand(before);String sv=before.path("kienNghiSinhVien").get(0).path("id").asText();((ObjectNode)n.withArray("kienNghiSinhVien").get(0)).put("noiDung","Updated original SV");n.withArray("kienNghiGvcn").removeAll();
        var r=call("PUT",path(schedule),token("PRESIDENT"),n);assertThat(r.status()).isEqualTo(200);assertThat(r.body().path("kienNghiSinhVien").get(0).path("id").asText()).isEqualTo(sv);assertThat(r.body().path("kienNghiGvcn")).isEmpty();assertThat(r.body().path("thongTinChot")).isEqualTo(before.path("thongTinChot"));
        assertThat(call("PUT",path(schedule),token("PRESIDENT"),n).body().path("code").asText()).isEqualTo("VERSION_CONFLICT");
    }
    @Test void BB01_HTTP_05_badForeignRecommendationRollsBackRoot() throws Exception { var d=detail();var n=savedCommand(d);n.withArray("kienNghiSinhVien").addObject().put("id",Long.toString(Long.MAX_VALUE)).put("noiDung","Foreign original");var before=fingerprint();assertThat(call("PUT",path(schedule),token("PRESIDENT"),n).status()).isEqualTo(400);assertThat(fingerprint()).isEqualTo(before);assertThat(detail()).isEqualTo(d); }
    @Test void BB01_HTTP_06_auditFaultRollsBackRootAndRecommendations() throws Exception { var d=detail();var n=savedCommand(d);n.withArray("kienNghiGvcn").addObject().putNull("id").put("noiDung","Must roll back");var before=fingerprint();FAIL_AUDIT.set(true);try { assertThat(call("PUT",path(schedule),token("PRESIDENT"),n).status()).isEqualTo(500); } finally { FAIL_AUDIT.set(false); }assertThat(fingerprint()).isEqualTo(before);assertThat(detail()).isEqualTo(d); }
    @Test void BB01_HTTP_07_unpublishedAndLockedSchedules() throws Exception { long unpublished=Long.parseLong(required("UNPUBLISHED_SCHEDULE")),locked=Long.parseLong(required("LOCKED_SCHEDULE"));assertThat(call("GET",path(unpublished),token("PRESIDENT"),null).status()).isEqualTo(404);assertThat(call("PUT",path(unpublished),token("PRESIDENT"),command(null)).body().path("code").asText()).isEqualTo("SHCN_DOT_CHUA_PHAT_HANH");assertThat(call("PUT",path(locked),token("PRESIDENT"),command(null)).body().path("code").asText()).isEqualTo("SHCN_BIEN_BAN_DA_KHOA"); }
    @Test void BB01_HTTP_08_scopedListCountAndPagination() throws Exception {
        String round=detail().path("dotId").asText(),base="/api/shcn/bien-ban-lop?dotId="+round+"&size=1&trangThai=DANG_SOAN";
        var page=call("GET",base,token("PRESIDENT"),null);assertThat(page.status()).isEqualTo(200);assertThat(page.body().path("totalElements").asInt()).isEqualTo(1);assertThat(page.body().path("items").get(0).path("lichHopId").asText()).isEqualTo(Long.toString(schedule));
        var next=call("GET",base+"&page=1",token("PRESIDENT"),null);assertThat(next.status()).isEqualTo(200);assertThat(next.body().path("totalElements").asInt()).isEqualTo(1);assertThat(next.body().path("items")).isEmpty();
        var other=call("GET",base,token("OTHER_PRESIDENT"),null);assertThat(other.status()).isEqualTo(200);for(var item:other.body().path("items"))assertThat(item.path("lichHopId").asText()).isNotEqualTo(Long.toString(schedule));
    }
    @Test void BB01_HTTP_09_databaseTriggersProtectSubmittedMinutesAndOriginals() {
        long locked=Long.parseLong(required("LOCKED_SCHEDULE"));
        var root=jdbc.queryForMap("SELECT id,trang_thai,noi_dung FROM shcn.shcn_bien_ban_lop WHERE ma_lich_hop=?",locked);
        assertThat(root.get("trang_thai")).isIn("CHO_LOP_TRUONG_KY","CHO_GVCN_KY","HOAN_TAT");
        var tx=new TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(s->{jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET noi_dung=N'{\"forbidden\":true}' WHERE id=?",root.get("id"));return null;})).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT noi_dung FROM shcn.shcn_bien_ban_lop WHERE id=?",String.class,root.get("id"))).isEqualTo(root.get("noi_dung"));
        var originals=jdbc.queryForList("SELECT id,noi_dung FROM shcn.shcn_kien_nghi WHERE ma_bien_ban=? AND loai_ban_ghi='GOC'",root.get("id"));assertThat(originals).isNotEmpty();
        var original=originals.getFirst();assertThatThrownBy(()->tx.execute(s->{jdbc.update("UPDATE shcn.shcn_kien_nghi SET noi_dung=N'forbidden edit' WHERE id=?",original.get("id"));return null;})).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT noi_dung FROM shcn.shcn_kien_nghi WHERE id=?",String.class,original.get("id"))).isEqualTo(original.get("noi_dung"));
    }
}
