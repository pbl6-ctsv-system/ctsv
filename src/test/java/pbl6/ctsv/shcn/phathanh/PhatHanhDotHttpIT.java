package pbl6.ctsv.shcn.phathanh;

import com.fasterxml.jackson.databind.*;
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
import static org.assertj.core.api.Assertions.*;

/** Real HTTPS/Auth/Foundation/JPA/SQL. NOT RUN in CV10: owner declined creation of a V81 test DB.
 * Requires an owner-provisioned V81 test copy, SHCN-CV-10 marker, a synthetic approved round with
 * full IAM/president coverage and copied DEV synthetic accounts. Never migrates, creates or resets.
 * The ordered race publishes that round permanently inside the disposable test DB; never targets DEV.
 * The signed prerequisite is fixture evidence, not a new CA acceptance test. No CA/files network calls.
 */
@EnabledIfSystemProperty(named="shcn.cv10.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS) @TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,PhatHanhDotHttpIT.Database.class},properties={
 "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
 "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
 "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=false","ctsv.files.enabled=false",
 "ctsv.mghp.applications.enabled=true","server.address=127.0.0.1"})
class PhatHanhDotHttpIT {
 static final PhatHanhTestKeys KEYS=new PhatHanhTestKeys();static final AtomicBoolean FAIL_AUDIT=new AtomicBoolean();
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SHCN_CV10_TEST_SOURCE"));}
 static String required(String key){String v=System.getenv(key);if(v==null||v.isBlank())throw new IllegalStateException("Explicit "+key+" fixture configuration required");return v;}
 @TestConfiguration(proxyBeanMethods=false) static class Database {
  @Bean DataSource cv10Source(){
   String name=required("SHCN_CV10_TEST_DATABASE"),port=required("P00_SQL_PORT");
   if(!Boolean.getBoolean("shcn.cv10.test.enabled")||!name.matches("ctsv_shcn_cv10_test_[A-Za-z0-9_]+")||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Explicit CV10 test DB/port required; DEV forbidden");
   var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
   var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);var j=new JdbcTemplate(ds);
   var meta=j.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_cv10_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
   assertThat(meta).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-CV-10");
   var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("81");return ds;
  }
  @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){@Override public int update(String sql,Object...args){int n=super.update(sql,args);if(sql.contains("INSERT dbo.nhat_ky_thao_tac")&&FAIL_AUDIT.compareAndSet(true,false))throw new IllegalStateException("CV10 synthetic audit fault");return n;}};}
 }
 @Autowired JdbcTemplate jdbc;@LocalServerPort int port;long dot;HttpClient client;String cv,pp;
 final ObjectMapper json=new ObjectMapper();
 @BeforeAll void fixture(){dot=Long.parseLong(required("SHCN_CV10_TEST_ROUND"));assertThat(dot).isPositive();assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("DA_DUYET_KY");client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(5)).build();cv=account("dev.chuyenvien");pp=account("dev.phophong");}
 String account(String username){var a=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",username);return KEYS.token(UUID.fromString(a.get("ID").toString()),((Number)a.get("PhienBanToken")).longValue());}
 record Reply(int status,JsonNode body){}
 String path(String suffix){return "/api/shcn/dot-sinh-hoat/"+dot+"/"+suffix;}
 Reply call(String method,String path,String token,Object body)throws Exception{var r=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(40)).header("X-CSRF-Protection","1");if(token!=null)r.header("Authorization","Bearer "+token);if(body!=null)r.header("Content-Type","application/json");var response=client.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());return new Reply(response.statusCode(),response.body().isBlank()?json.nullNode():json.readTree(response.body()));}
 void error(Reply r,int status,String code){assertThat(r.status()).isEqualTo(status);assertThat(r.body().path("code").asText()).isEqualTo(code);}
 JsonNode check()throws Exception{var r=call("GET",path("kiem-tra-phat-hanh"),cv,null);assertThat(r.status()).isEqualTo(200);return r.body();}
 Map<String,String> command()throws Exception{return Map.of("expectedVersion",check().path("version").asText());}
 long notices(){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao n JOIN shcn.shcn_lich_hop_lop l ON n.doi_tuong_id=CONVERT(nvarchar(128),l.id) WHERE n.ma_phan_he=N'SHCN' AND n.loai_doi_tuong=N'shcn_lich_hop' AND l.ma_dot=?",Long.class,dot);}
 @Test void CV10_HTTP_01_realAuthenticationAndNegativePublishRoles()throws Exception{error(call("GET",path("kiem-tra-phat-hanh"),null,null),401,"UNAUTHENTICATED");for(String name:List.of("dev.phophong","dev.truongkhoa","dev.giangvien","dev.loptruong"))error(call("POST",path("phat-hanh"),account(name),Map.of()),403,"FORBIDDEN");assertThat(check().path("duocPhatHanh").asBoolean()).as("Provide a ready synthetic round in this test copy").isTrue();assertThat(notices()).isZero();}
 @Test void CV10_HTTP_02_missingTeacherRollsBackAndLeavesTemplateDraft()throws Exception{
  String source=required("SHCN_CV10_TEST_SOURCE");var teacher=jdbc.queryForMap("SELECT TOP(1) cb.id,cb.nguoi_dung_id FROM dbo.can_bo cb JOIN dbo.he_thong_ngoai h ON h.id=cb.he_thong_nguon_id JOIN shcn.shcn_lich_hop_lop l ON l.ma_giao_vien=cb.ma_cb WHERE h.ma=? AND l.ma_dot=? ORDER BY l.id",source,dot);
  try{jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id=NULL WHERE id=?",teacher.get("id"));var r=call("POST",path("phat-hanh"),cv,command());error(r,409,"SHCN_THIEU_TAI_KHOAN_PHAT_HANH");assertThat(r.body().path("lopLoi")).isNotEmpty();assertThat(notices()).isZero();assertDraft();}finally{jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?",teacher.get("nguoi_dung_id"),teacher.get("id"));}
 }
 void assertDraft(){assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?",String.class,dot)).isEqualTo("NHAP");assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("DA_DUYET_KY");}
 @Test void CV10_HTTP_03_auditFaultRollsBackEveryWrite()throws Exception{var before=command();FAIL_AUDIT.set(true);try{assertThat(call("POST",path("phat-hanh"),cv,before).status()).isEqualTo(500);}finally{FAIL_AUDIT.set(false);}assertThat(notices()).isZero();assertDraft();assertThat(command()).isEqualTo(before);}
 @Test void CV10_HTTP_04_concurrentPublishHasOneWinnerAndNoDuplicates()throws Exception{
  var command=command();try(var pool=Executors.newFixedThreadPool(2)){var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return call("POST",path("phat-hanh"),cv,command);});var b=pool.submit(()->{start.await();return call("POST",path("phat-hanh"),cv,command);});start.countDown();assertThat(List.of(a.get(50,TimeUnit.SECONDS).status(),b.get(50,TimeUnit.SECONDS).status())).containsExactlyInAnyOrder(200,409);}
  long classes=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?",Long.class,dot);assertThat(notices()).isEqualTo(classes);assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?",String.class,dot)).isEqualTo("DA_KHOA");error(call("POST",path("phat-hanh"),cv,command),409,"SHCN_DOT_DA_PHAT_HANH");
 }
 @Test void CV10_HTTP_05_inboxReadAndProgressGroupsFilters()throws Exception{
  var recipient=jdbc.queryForMap("SELECT TOP(1) r.nguoi_dung_id,r.thong_bao_id,a.ID,a.PhienBanToken FROM dbo.nguoi_nhan_thong_bao r JOIN dbo.thong_bao n ON n.id=r.thong_bao_id JOIN shcn.shcn_lich_hop_lop l ON n.doi_tuong_id=CONVERT(nvarchar(128),l.id) JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=r.nguoi_dung_id JOIN dbo.TaiKhoan a ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) WHERE l.ma_dot=? AND n.ma_phan_he=N'SHCN' AND n.loai_doi_tuong=N'shcn_lich_hop' AND d.ma_nha_cung_cap=? ORDER BY n.id",dot,PhatHanhTestKeys.ISSUER);
  String token=KEYS.token(UUID.fromString(recipient.get("ID").toString()),((Number)recipient.get("PhienBanToken")).longValue());assertThat(call("GET","/api/ctsv/toi/thong-bao?size=100",token,null).status()).isEqualTo(200);assertThat(call("PUT","/api/ctsv/toi/thong-bao/"+recipient.get("thong_bao_id")+"/da-doc",token,null).status()).isEqualTo(200);
  var r=call("GET",path("tien-do-thong-bao"),cv,null);assertThat(r.status()).isEqualTo(200);assertThat(r.body().path("tong").path("soDaDoc").asLong()).isPositive();assertThat(r.body().path("tong").path("soDaChuyenThanhCong").asLong()).isEqualTo(r.body().path("tong").path("tongSoNguoiNhan").asLong());assertThat(r.body().path("theoNhom")).hasSize(3);
  var first=r.body().path("theoLop").get(0);var filtered=call("GET",path("tien-do-thong-bao")+"?maLop="+first.path("maLop").asText()+"&maKhoa="+first.path("maKhoa").asText(),cv,null);assertThat(filtered.status()).isEqualTo(200);assertThat(filtered.body().path("theoLop")).hasSize(1);
 }
 @Test void CV10_HTTP_06_publishedRoundTemplateAndScheduleImmutable(){assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET ten_dot=ten_dot WHERE id=?",dot)).hasMessageContaining("51705");assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET ten_mau=ten_mau WHERE ma_dot=?",dot)).hasMessageContaining("51802");assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET ma_giao_vien=ma_giao_vien WHERE ma_dot=?",dot)).isInstanceOf(org.springframework.dao.DataAccessException.class);}
}
