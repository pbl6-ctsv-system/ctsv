package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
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
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningPdf;
import static org.assertj.core.api.Assertions.*;

/** Opt-in SQL/HTTPS/Auth/CA DUT/Cloudinary REAL. No provisioning, migration, cleanup or DEV fallback.
 * Requires explicit BCK02-owned DB and synthetic published draft/roles. Commits shared append-only history.
 * Faults after receipt deliberately prove SQL rollback, then resume the SAME attempt without signing again.
 */
@EnabledIfSystemProperty(named="shcn.bck02.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS) @TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,BaoCaoKhoaSigningHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=true","ctsv.shcn.signing.mode=TEST",
    "ctsv.files.enabled=true","ctsv.files.cloudinary.enabled=true","ca-dut.enabled=true","server.address=127.0.0.1"})
class BaoCaoKhoaSigningHttpIT {
    static final BaoCaoKhoaTestKeys KEYS=new BaoCaoKhoaTestKeys();
    static final AtomicBoolean FAIL_NOTIFICATION=new AtomicBoolean(),FAIL_FINAL_AUDIT=new AtomicBoolean();
    static String required(String key){String s=System.getenv("SHCN_BCK02_TEST_"+key);if(s==null||s.isBlank())throw new IllegalStateException("Explicit BCK02 fixture variable required: "+key);return s;}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SOURCE"));r.add("ctsv.shcn.signing.provider-id",()->required("CA_PROVIDER_ID"));r.add("ctsv.shcn.signing.category-id",()->required("CA_CATEGORY_ID"));}
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource dataSource(){
            String name=required("DATABASE"),port=System.getenv("P00_SQL_PORT");
            if(!Boolean.getBoolean("shcn.bck02.test.enabled")||!name.matches("ctsv_shcn_bck02_test_[A-Za-z0-9_]+")||port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Explicit BCK02 test DB/port required; DEV forbidden");
            var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
            var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);
            var jdbc=new JdbcTemplate(ds);var meta=jdbc.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_bck02_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
            assertThat(meta).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-BCK-02");
            var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){
            @Override public int update(String sql,Object...args){int changed=super.update(sql,args);

                if(sql.contains("INSERT dbo.nhat_ky_thao_tac")&&Arrays.asList(args).contains("TRUONG_KHOA_KY_BAO_CAO_GUI_CTSV")&&FAIL_FINAL_AUDIT.compareAndSet(true,false))throw new IllegalStateException("BCK02 synthetic final audit fault");return changed;
            }
            @Override public <T>T queryForObject(String sql,Class<T> type,Object...args){
                T result=super.queryForObject(sql,type,args);
                if(sql.contains("INSERT dbo.thong_bao(")&&FAIL_NOTIFICATION.compareAndSet(true,false))throw new IllegalStateException("BCK02 synthetic notification fault");
                return result;
            }
        };}
    }
    @Autowired JdbcTemplate jdbc;@Autowired PlatformTransactionManager transactions;@LocalServerPort int port;
    HttpClient client;long report;int pages=1;String base;final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
    @BeforeAll void fixture(){
        report=Long.parseLong(required("REPORT"));base="/api/shcn/bao-cao-khoa/"+report;
        var row=jdbc.queryForMap("SELECT b.trang_thai,d.trang_thai round_state,b.ma_ho_so_tai_lieu FROM shcn.shcn_bao_cao_khoa b JOIN shcn.shcn_dot_sinh_hoat d ON d.id=b.ma_dot WHERE b.id=?",report);
        assertThat(row.get("trang_thai")).isEqualTo("DANG_SOAN");assertThat(row.get("round_state")).isEqualTo("DA_PHAT_HANH");assertThat(row.get("ma_ho_so_tai_lieu")).isNull();
        client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(10)).build();
    }
    String token(String alias){return tokens.computeIfAbsent(alias,key->{var a=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",required(key));return KEYS.token(UUID.fromString(a.get("ID").toString()),((Number)a.get("PhienBanToken")).longValue());});}
    record Reply(int status,JsonNode body) {}
    HttpResponse<byte[]> raw(String method,String path,String bearer,JsonNode body)throws Exception{
        var b=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(70)).header("X-CSRF-Protection","1");if(bearer!=null)b.header("Authorization","Bearer "+bearer);if(body!=null)b.header("Content-Type","application/json");
        return client.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    Reply call(String method,String path,String actor,JsonNode body)throws Exception{var r=raw(method,path,actor==null?null:token(actor),body);assertThat(r.headers().firstValue("Cache-Control").orElse("")).contains("no-store");return new Reply(r.statusCode(),json.readTree(r.body()));}
    JsonNode dossier(String actor)throws Exception{var r=call("GET",base+"/ho-so-ky",actor,null);assertThat(r.status()).isEqualTo(200);return r.body();}
    ObjectNode version(String actor)throws Exception{return json.createObjectNode().put("version",dossier(actor).path("version").asText());}
    ObjectNode sign(String actor,int step)throws Exception{var n=version(actor);return n.put("soTrang",pages).put("x",step==1?60:320).put("y",60).put("width",180).put("height",70);}
    long request(){return jdbc.queryForObject("SELECT q.id FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id JOIN dbo.van_ban v ON v.id=p.van_ban_id JOIN shcn.shcn_bao_cao_khoa b ON b.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban) WHERE b.id=? AND q.phien_ban_adapter=N'ctsv-shcn-bc-khoa-v1'",Long.class,report);}
    long count(String table){if(!Set.of("bien_nhan_ky","tep_ket_qua_ky","lan_goi_dich_vu_ky","buoc_ky").contains(table))throw new IllegalArgumentException();return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table+" WHERE yeu_cau_ky_id=?",Long.class,request());}
    void await(String actor,String state,boolean error)throws Exception{
        long deadline=System.nanoTime()+Duration.ofSeconds(150).toNanos();while(System.nanoTime()<deadline){var d=dossier(actor);if(state.equals(d.path("trangThai").asText())&&(!error||!d.path("maLoi").isNull()))return;Thread.sleep(250);}fail("BCK02 worker did not reach expected state");
    }
    byte[] pdf(JsonNode file,String actor)throws Exception{var r=raw("GET","/api/ctsv/tep/"+file.path("id").asText()+"/noi-dung",token(actor),null);assertThat(r.statusCode()).isEqualTo(200);assertThat(CaPdfPreflight.sha256(r.body())).isEqualTo(file.path("sha256").asText());return r.body();}
    long notices(){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN' AND loai_doi_tuong=N'shcn_bao_cao_khoa' AND doi_tuong_id=?",Long.class,Long.toString(report));}
    @Test void BCK02_HTTP_01_boundariesDoNotWrite()throws Exception{
        assertThat(call("GET",base+"/ho-so-ky",null,null).status()).isEqualTo(401);
        for(String actor:List.of("OTHER_FACULTY","DENIED","SPECIALIST"))assertThat(call("GET",base+"/ho-so-ky",actor,null).status()).isEqualTo(404);
        assertThat(call("POST",base+"/truong-khoa-ky","SECRETARY",sign("SECRETARY",1)).status()).isEqualTo(403);
        assertThat(call("POST",base+"/truong-khoa-ky","HEAD",sign("HEAD",2)).status()).isEqualTo(409);
        var body=sign("HEAD",2);assertThat(call("POST",base+"/truong-khoa-ky","OTHER_FACULTY",body).status()).isEqualTo(404);
        assertThat(notices()).isZero();
    }
    @Test void BCK02_HTTP_02_previewBindsAndRejectsStaleContent()throws Exception{
        var old=version("SECRETARY");var preview=call("POST",base+"/xem-truoc-pdf","SECRETARY",old);assertThat(preview.status()).isEqualTo(200);
        pages=BaoCaoKhoaSigningPdf.pages(pdf(preview.body().path("tepGoc"),"SECRETARY"));
        assertThat(raw("GET","/api/ctsv/tep/"+preview.body().path("tepGoc").path("id").asText()+"/noi-dung",token("SPECIALIST"),null).statusCode()).isEqualTo(404);
        assertThat(call("POST",base+"/xem-truoc-pdf","SECRETARY",old).body().path("code").asText()).isEqualTo("VERSION_CONFLICT");
        var content=(ObjectNode)json.readTree(jdbc.queryForObject("SELECT muc_ii_noi_dung FROM shcn.shcn_bao_cao_khoa WHERE id=?",String.class,report));
        content.put("tinhHinhThucHien","BCK02 synthetic content changed after preview");
        var edit=version("SECRETARY");edit.set("mucIiNoiDung",content);
        assertThat(call("PUT",base,"SECRETARY",edit).status()).isEqualTo(200);
        assertThat(call("POST",base+"/thu-ky-ky","SECRETARY",sign("SECRETARY",1)).body().path("code").asText()).isEqualTo("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF");
        var renewed=call("POST",base+"/xem-truoc-pdf","SECRETARY",version("SECRETARY"));assertThat(renewed.status()).isEqualTo(200);
        pages=BaoCaoKhoaSigningPdf.pages(pdf(renewed.body().path("tepGoc"),"HEAD"));
    }
    @Test void BCK02_HTTP_03_firstNotificationFaultRollsBackAndKeepsReceipt()throws Exception{
        // A legacy draft may have false flags. First consent must normalize them before V80 locks the set.
        jdbc.update("UPDATE k SET duoc_chon_gui_ctsv=0 FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE b.id=? AND k.loai_ban_ghi='GOC'",report);
        FAIL_NOTIFICATION.set(true);assertThat(call("POST",base+"/thu-ky-ky","SECRETARY",sign("SECRETARY",1)).status()).isEqualTo(202);
        assertThat(jdbc.queryForList("SELECT k.duoc_chon_gui_ctsv FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE b.id=? AND k.loai_ban_ghi='GOC'",Boolean.class,report)).isNotEmpty().containsOnly(true);
        await("SECRETARY","CHO_THU_KY_KHOA_KY",true);assertThat(FAIL_NOTIFICATION.get()).isFalse();
        assertThat(count("bien_nhan_ky")).isEqualTo(1);assertThat(count("tep_ket_qua_ky")).isZero();assertThat(count("buoc_ky")).isEqualTo(2);assertThat(notices()).isZero();
    }
    @Test void BCK02_HTTP_04_reconcileFirstNotifiesOnlyHeadsInFaculty()throws Exception{
        assertThat(call("POST",base+"/doi-soat-ky","HEAD",version("HEAD")).status()).isEqualTo(403);
        assertThat(call("POST",base+"/doi-soat-ky","SECRETARY",version("SECRETARY")).status()).isEqualTo(202);await("HEAD","CHO_TRUONG_KHOA_KY",false);
        assertThat(count("bien_nhan_ky")).isEqualTo(1);assertThat(count("tep_ket_qua_ky")).isEqualTo(1);assertThat(count("lan_goi_dich_vu_ky")).isEqualTo(1);assertThat(notices()).isEqualTo(1);
        var recipients=jdbc.queryForList("SELECT n.nguoi_dung_id FROM dbo.nguoi_nhan_thong_bao n JOIN dbo.thong_bao t ON t.id=n.thong_bao_id WHERE t.loai_doi_tuong=N'shcn_bao_cao_khoa' AND t.doi_tuong_id=?",Long.class,Long.toString(report));
        assertThat(recipients).contains(user("HEAD")).doesNotContain(user("OTHER_FACULTY"),user("SPECIALIST"));
        for(long user:recipients)assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id AND r.ma=N'shcn_truong_khoa' JOIN dbo.don_vi f ON f.id=p.don_vi_id JOIN shcn.shcn_bao_cao_khoa b ON b.ma_khoa=f.ma COLLATE Latin1_General_100_BIN2 WHERE p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN' AND b.id=?",Long.class,user,report)).isGreaterThan(0);
        assertThat(call("POST",base+"/truong-khoa-ky","HEAD",sign("HEAD",2).put("x",70)).body().path("code").asText()).isEqualTo("CA_GEOMETRY_OVERLAP");
        assertThat(call("POST",base+"/truong-khoa-ky","OTHER_FACULTY",sign("HEAD",2)).status()).isEqualTo(404);
        var tx=new TransactionTemplate(transactions);tx.executeWithoutResult(s->{s.setRollbackOnly();assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1-duoc_chon_gui_ctsv WHERE id=?",Long.parseLong(required("RECOMMENDATION")))).isInstanceOf(org.springframework.dao.DataAccessException.class);});
    }
    @Test void BCK02_HTTP_05_finalAuditFaultPreservesFirstThenCompletesAtomically()throws Exception{
        var selected=jdbc.queryForList("SELECT id,duoc_chon_gui_ctsv,noi_dung FROM shcn.shcn_kien_nghi WHERE ma_dot=(SELECT ma_dot FROM shcn.shcn_bao_cao_khoa WHERE id=?) AND ma_khoa=(SELECT ma_khoa FROM shcn.shcn_bao_cao_khoa WHERE id=?) ORDER BY id",report,report);
        FAIL_FINAL_AUDIT.set(true);assertThat(call("POST",base+"/truong-khoa-ky","HEAD",sign("HEAD",2)).status()).isEqualTo(202);await("HEAD","CHO_TRUONG_KHOA_KY",true);
        assertThat(FAIL_FINAL_AUDIT.get()).isFalse();assertThat(count("bien_nhan_ky")).isEqualTo(2);assertThat(count("tep_ket_qua_ky")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT ngay_gui_ctsv FROM shcn.shcn_bao_cao_khoa WHERE id=?",java.time.OffsetDateTime.class,report)).isNull();
        assertThat(call("GET",base+"/ho-so-ky","SPECIALIST",null).status()).isEqualTo(404);
        assertThat(call("POST",base+"/doi-soat-ky","HEAD",version("HEAD")).status()).isEqualTo(202);await("HEAD","HOAN_TAT_DA_GUI_CTSV",false);
        assertThat(count("bien_nhan_ky")).isEqualTo(2);assertThat(count("tep_ket_qua_ky")).isEqualTo(2);assertThat(count("lan_goi_dich_vu_ky")).isEqualTo(2);assertThat(notices()).isEqualTo(2);
        var d=dossier("HEAD");byte[] first=pdf(d.path("tepSauBuoc1"),"HEAD"),last=pdf(d.path("tepHoanTat"),"SPECIALIST");BaoCaoKhoaSigningPdf.verify(first,last,CaPdfPreflight.sha256(last),2);
        for(String actor:List.of("SECRETARY","HEAD","SPECIALIST"))pdf(d.path("tepHoanTat"),actor);
        assertThat(raw("GET","/api/ctsv/tep/"+d.path("tepHoanTat").path("id").asText()+"/noi-dung",token("OTHER_FACULTY"),null).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT ma_truong_khoa FROM shcn.shcn_bao_cao_khoa WHERE id=?",String.class,report)).isEqualTo(jdbc.queryForObject("SELECT ma_cb FROM dbo.can_bo WHERE nguoi_dung_id=?",String.class,user("HEAD")));
        assertThat(jdbc.queryForObject("SELECT ngay_gui_ctsv FROM shcn.shcn_bao_cao_khoa WHERE id=?",java.time.OffsetDateTime.class,report)).isNotNull();
        assertThat(jdbc.queryForList("SELECT id,duoc_chon_gui_ctsv,noi_dung FROM shcn.shcn_kien_nghi WHERE ma_dot=(SELECT ma_dot FROM shcn.shcn_bao_cao_khoa WHERE id=?) AND ma_khoa=(SELECT ma_khoa FROM shcn.shcn_bao_cao_khoa WHERE id=?) ORDER BY id",report,report)).isEqualTo(selected);
        assertThat(jdbc.queryForList("SELECT k.duoc_chon_gui_ctsv FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE b.id=? AND k.loai_ban_ghi='GOC'",Boolean.class,report)).isNotEmpty().containsOnly(true);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nguoi_nhan_thong_bao n JOIN dbo.thong_bao t ON t.id=n.thong_bao_id WHERE t.loai_doi_tuong=N'shcn_bao_cao_khoa' AND t.doi_tuong_id=? AND n.nguoi_dung_id=?",Long.class,Long.toString(report),user("SPECIALIST"))).isEqualTo(1);
    }
    long user(String actor){return jdbc.queryForObject("SELECT DISTINCT d.nguoi_dung_id FROM dbo.dinh_danh_dang_nhap d JOIN dbo.TaiKhoan a ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) WHERE d.ma_nha_cung_cap=? AND d.thoi_diem_xac_minh IS NOT NULL AND a.TenDangNhap=?",Long.class,BaoCaoKhoaTestKeys.ISSUER,required(actor));}
    @Test void BCK02_HTTP_06_finalReportAndVerifiedArtifactsAreImmutable(){
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(s->{s.setRollbackOnly();assertThatThrownBy(()->jdbc.update("UPDATE dbo.tep_ket_qua_ky SET loai_tep_ket_qua=N'final_signed_pdf' WHERE yeu_cau_ky_id=? AND loai_tep_ket_qua=N'step_signed_pdf'",request())).isInstanceOf(org.springframework.dao.DataAccessException.class);});
        tx.executeWithoutResult(s->{s.setRollbackOnly();assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET muc_ii_noi_dung=N'{}' WHERE id=?",report)).isInstanceOf(org.springframework.dao.DataAccessException.class);});
    }
}
