package pbl6.ctsv.shcn.xemlich;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pbl6.ctsv.shcn.lichhop.service.LichHopAsyncRunner;
import static org.assertj.core.api.Assertions.*;

/** Real HTTPS/Auth/SQL read-only acceptance, never run against DEV. NOT VERIFIED until the owner
 * supplies a V81 test DB with marker and the documented two-teacher handover/participant fixtures.
 * No create/migrate/seed/reset. Signing and schedule jobs disabled; no provider/file calls.
 */
@EnabledIfSystemProperty(named="shcn.lich01.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,XemLichHttpIT.Database.class},properties={
 "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
 "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
 "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=false","ctsv.files.enabled=false","server.address=127.0.0.1"})
class XemLichHttpIT {
 static final XemLichTestKeys KEYS=new XemLichTestKeys();
 static String required(String key){String value=System.getenv(key);if(value==null||value.isBlank())throw new IllegalStateException("Explicit "+key+" fixture configuration required");return value;}
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SHCN_LICH01_TEST_SOURCE"));}
 @MockitoBean LichHopAsyncRunner scheduleJobs;
 @TestConfiguration(proxyBeanMethods=false) static class Database {
  @Bean DataSource lich01Source(){String name=required("SHCN_LICH01_TEST_DATABASE"),port=required("P00_SQL_PORT");if(!Boolean.getBoolean("shcn.lich01.test.enabled")||!name.matches("ctsv_shcn_lich01_test_[A-Za-z0-9_]+")||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Owned LICH01 test DB/port required; DEV forbidden");
   var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);var j=new JdbcTemplate(ds);
   var meta=j.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_lich01_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
   assertThat(meta).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-LICH-01");var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("81");return ds;
  }
 }
 @Autowired JdbcTemplate jdbc;@LocalServerPort int port;HttpClient client;long dot,unpublished;String classroom;Map<String,Object> before;
 final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
 @BeforeAll void setup(){dot=Long.parseLong(required("SHCN_LICH01_TEST_ROUND"));unpublished=Long.parseLong(required("SHCN_LICH01_TEST_UNPUBLISHED_ROUND"));classroom=required("SHCN_LICH01_TEST_CLASS");assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("DA_PHAT_HANH");assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,unpublished)).isNotEqualTo("DA_PHAT_HANH");client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(5)).build();before=fingerprint();}
 @AfterAll void noMutation(){if(before!=null)assertThat(fingerprint()).isEqualTo(before);}
 Map<String,Object> fingerprint(){return jdbc.queryForMap("SELECT (SELECT COUNT_BIG(*) FROM shcn.shcn_dot_sinh_hoat) rounds,(SELECT SUM(CONVERT(bigint,phien_ban_ghi)) FROM shcn.shcn_dot_sinh_hoat) round_versions,(SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop) schedules,(SELECT SUM(CONVERT(bigint,phien_ban_ghi)) FROM shcn.shcn_lich_hop_lop) schedule_versions,(SELECT COUNT_BIG(*) FROM shcn.shcn_bien_ban_lop) minutes,(SELECT SUM(CONVERT(bigint,phien_ban_ghi)) FROM shcn.shcn_bien_ban_lop) minutes_versions");}
 String token(String alias){return tokens.computeIfAbsent(alias,key->{var account=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",required("SHCN_LICH01_TEST_"+key));return KEYS.token(UUID.fromString(account.get("ID").toString()),((Number)account.get("PhienBanToken")).longValue());});}
 record Reply(int status,JsonNode body){}
 Reply get(String suffix,String alias)throws Exception{var r=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+"/api/shcn/lich-cua-toi"+suffix)).GET().timeout(Duration.ofSeconds(30));if(alias!=null)r.header("Authorization","Bearer "+token(alias));var response=client.send(r.build(),HttpResponse.BodyHandlers.ofString());assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");return new Reply(response.statusCode(),json.readTree(response.body()));}
 JsonNode list(String alias,String filter)throws Exception{var r=get("?dotId="+dot+filter,alias);assertThat(r.status()).isEqualTo(200);return r.body();}
 @Test void LICH01_HTTP_01_requiresAuthentication()throws Exception{for(String suffix:List.of("","/quyen"))assertThat(get(suffix,null).status()).isEqualTo(401);}
 @Test void LICH01_HTTP_02_unrelatedRoleDeniedAndProbeSafe()throws Exception{assertThat(get("","DENIED").status()).isEqualTo(403);var r=get("/quyen","DENIED");assertThat(r.status()).isEqualTo(200);assertThat(r.body().path("xemLich").asBoolean()).isFalse();}
 @Test void LICH01_HTTP_03_studentAndPresidentSeeOwnSemesterClass()throws Exception{for(String alias:List.of("STUDENT","DELAYED_STUDENT","PRESIDENT")){var r=list(alias,"");assertThat(r.path("items")).isNotEmpty();for(var item:r.path("items")){assertThat(item.path("trangThaiDot").asText()).isEqualTo("DA_PHAT_HANH");assertThat(item.path("duocKyBienBan").asBoolean()).isFalse();if(alias.equals("PRESIDENT"))assertThat(item.path("laLopTruong").asBoolean()).isTrue();}
   var expected=jdbc.queryForMap("SELECT TOP(1) l.ma FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap i ON i.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) JOIN dbo.sinh_vien s ON s.nguoi_dung_id=i.nguoi_dung_id JOIN dbo.he_thong_ngoai src ON src.id=s.he_thong_nguon_id AND src.ma=? JOIN shcn.shcn_dot_sinh_hoat d ON d.id=? JOIN dbo.hoc_ky h ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=src.id LEFT JOIN dbo.phan_lop_ren_luyen p ON p.sinh_vien_id=s.id AND p.hoc_ky_id=h.id AND p.he_thong_nguon_id=src.id AND p.dang_hien_dien_nguon=1 JOIN dbo.lop_sinh_hoat l ON l.id=CASE WHEN p.sinh_vien_id IS NULL THEN s.lop_hien_tai_id ELSE p.lop_ren_luyen_id END WHERE a.TenDangNhap=? AND i.ma_nha_cung_cap=?",required("SHCN_LICH01_TEST_SOURCE"),dot,required("SHCN_LICH01_TEST_"+alias),XemLichTestKeys.ISSUER);
   for(var item:r.path("items"))assertThat(item.path("maLop").asText()).isEqualTo(expected.get("ma"));
  }}
 @Test void LICH01_HTTP_04_oldTeacherHistoryRetainsOriginalChair()throws Exception{var r=list("OLD_GVCN","&cheDo=LICH_SU_DA_PHU_TRACH");assertThat(r.path("items")).isNotEmpty();for(var item:r.path("items")){assertThat(item.path("loaiHienThiGvcn").asText()).isEqualTo("LICH_SU_DA_PHU_TRACH");assertThat(item.path("cheDoBanGiao").asBoolean()).isFalse();}}
 @Test void LICH01_HTTP_05_newTeacherHandoverCannotSign()throws Exception{var r=list("NEW_GVCN","&cheDo=HO_SO_BAN_GIAO");assertThat(r.path("items")).isNotEmpty();var chair=jdbc.queryForMap("SELECT l.ma_giao_vien,c.ho_ten FROM shcn.shcn_lich_hop_lop l JOIN dbo.he_thong_ngoai s ON s.ma=? JOIN dbo.can_bo c ON c.ma_cb=l.ma_giao_vien AND c.he_thong_nguon_id=s.id WHERE l.ma_dot=? AND l.ma_lop=?",required("SHCN_LICH01_TEST_SOURCE"),dot,classroom);boolean found=false;for(var item:r.path("items")){assertThat(item.path("cheDoBanGiao").asBoolean()).isTrue();assertThat(item.path("duocKyBienBan").asBoolean()).isFalse();if(item.path("maLop").asText().equals(classroom)){found=true;assertThat(item.path("maGiaoVien").asText()).isEqualTo(chair.get("ma_giao_vien"));assertThat(item.path("tenGiaoVien").asText()).isEqualTo(chair.get("ho_ten"));}}assertThat(found).isTrue();}
 @Test void LICH01_HTTP_06_unrelatedTeacherDoesNotSeeFixtureRound()throws Exception{var r=list("OTHER_GVCN","");assertThat(r.path("items")).isEmpty();assertThat(r.path("totalElements").asLong()).isZero();}
 @Test void LICH01_HTTP_07_unpublishedRoundInvisibleToEveryParticipant()throws Exception{for(String alias:List.of("STUDENT","PRESIDENT","OLD_GVCN","NEW_GVCN")){var r=get("?dotId="+unpublished,alias);assertThat(r.status()).isEqualTo(200);assertThat(r.body().path("items")).isEmpty();assertThat(r.body().path("totalElements").asLong()).isZero();}}
 @Test void LICH01_HTTP_08_paginationKeepsScopedTotalAndBoundedItems()throws Exception{var all=list("NEW_GVCN","");var one=list("NEW_GVCN","&size=1");assertThat(one.path("items")).hasSize(1);assertThat(one.path("totalElements")).isEqualTo(all.path("totalElements"));assertThat(one.path("items").get(0)).isEqualTo(all.path("items").get(0));}
}
