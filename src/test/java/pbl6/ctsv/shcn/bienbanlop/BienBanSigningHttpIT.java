package pbl6.ctsv.shcn.bienbanlop;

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
import static org.assertj.core.api.Assertions.*;

/** Opt-in SQL/HTTPS/Auth/CA DUT/Cloudinary REAL. No provisioning, migration, cleanup or DEV fallback.
 * Requires explicit BB02-owned DB and synthetic published draft/roles. Commits shared append-only history.
 * Faults after receipt deliberately prove SQL rollback, then resume the SAME attempt without signing again.
 */
@EnabledIfSystemProperty(named="shcn.bb02.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS) @TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,BienBanSigningHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=true","ctsv.shcn.signing.mode=TEST",
    "ctsv.files.enabled=true","ctsv.files.cloudinary.enabled=true","ca-dut.enabled=true","server.address=127.0.0.1"})
class BienBanSigningHttpIT {
    static final BienBanLopTestKeys KEYS=new BienBanLopTestKeys();
    static final AtomicBoolean FAIL_NOTIFICATION=new AtomicBoolean(),FAIL_FINAL_AUDIT=new AtomicBoolean();
    static String required(String key){String s=System.getenv("SHCN_BB02_TEST_"+key);if(s==null||s.isBlank())throw new IllegalStateException("Explicit BB02 fixture variable required: "+key);return s;}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SOURCE"));r.add("ctsv.shcn.signing.provider-id",()->required("CA_PROVIDER_ID"));r.add("ctsv.shcn.signing.category-id",()->required("CA_CATEGORY_ID"));}
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource dataSource(){
            String name=required("DATABASE"),port=System.getenv("P00_SQL_PORT");
            if(!Boolean.getBoolean("shcn.bb02.test.enabled")||!name.matches("ctsv_shcn_bb02_test_[A-Za-z0-9_]+")||port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Explicit BB02 test DB/port required; DEV forbidden");
            var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
            var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);
            var jdbc=new JdbcTemplate(ds);var meta=jdbc.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_bb02_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
            assertThat(meta).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-BB-02");
            var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){
            @Override public int update(String sql,Object...args){int changed=super.update(sql,args);
                if(sql.contains("INSERT dbo.thong_bao(")&&FAIL_NOTIFICATION.compareAndSet(true,false))throw new IllegalStateException("BB02 synthetic notification fault");
                if(sql.contains("INSERT dbo.nhat_ky_thao_tac")&&Arrays.asList(args).contains("GVCN_KY_BIEN_BAN_HOAN_TAT")&&FAIL_FINAL_AUDIT.compareAndSet(true,false))throw new IllegalStateException("BB02 synthetic final audit fault");return changed;
            }
        };}
    }
    @Autowired JdbcTemplate jdbc;@Autowired PlatformTransactionManager transactions;@LocalServerPort int port;
    HttpClient client;long minutes,schedule;int pages=1;String base;final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
    @BeforeAll void fixture(){
        minutes=Long.parseLong(required("MINUTES"));base="/api/shcn/bien-ban-lop/"+minutes;
        var row=jdbc.queryForMap("SELECT b.ma_lich_hop,b.trang_thai,d.trang_thai round_state,b.ma_ho_so_tai_lieu FROM shcn.shcn_bien_ban_lop b JOIN shcn.shcn_dot_sinh_hoat d ON d.id=b.ma_dot WHERE b.id=?",minutes);
        assertThat(row.get("trang_thai")).isEqualTo("DANG_SOAN");assertThat(row.get("round_state")).isEqualTo("DA_PHAT_HANH");assertThat(row.get("ma_ho_so_tai_lieu")).isNull();schedule=((Number)row.get("ma_lich_hop")).longValue();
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
    long request(){return jdbc.queryForObject("SELECT q.id FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id JOIN dbo.van_ban v ON v.id=p.van_ban_id JOIN shcn.shcn_bien_ban_lop b ON b.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban) WHERE b.id=? AND q.phien_ban_adapter=N'ctsv-shcn-bb-lop-v1'",Long.class,minutes);}
    long count(String table){if(!Set.of("bien_nhan_ky","tep_ket_qua_ky","lan_goi_dich_vu_ky","buoc_ky").contains(table))throw new IllegalArgumentException();return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table+" WHERE yeu_cau_ky_id=?",Long.class,request());}
    void await(String actor,String state,boolean error)throws Exception{
        long deadline=System.nanoTime()+Duration.ofSeconds(150).toNanos();while(System.nanoTime()<deadline){var d=dossier(actor);if(state.equals(d.path("trangThai").asText())&&(!error||!d.path("maLoi").isNull()))return;Thread.sleep(250);}fail("BB02 worker did not reach expected state");
    }
    byte[] pdf(JsonNode file,String actor)throws Exception{var r=raw("GET","/api/ctsv/tep/"+file.path("id").asText()+"/noi-dung",token(actor),null);assertThat(r.statusCode()).isEqualTo(200);assertThat(CaPdfPreflight.sha256(r.body())).isEqualTo(file.path("sha256").asText());return r.body();}
    long notices(){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN' AND loai_doi_tuong=N'shcn_bien_ban_lop' AND doi_tuong_id=?",Long.class,Long.toString(minutes));}
    @Test void BB02_HTTP_01_boundariesDoNotWrite()throws Exception{
        assertThat(call("GET",base+"/ho-so-ky",null,null).status()).isEqualTo(401);
        for(String actor:List.of("OTHER_PRESIDENT","OTHER_FACULTY","DENIED"))assertThat(call("GET",base+"/ho-so-ky",actor,null).status()).isEqualTo(404);
        assertThat(call("POST",base+"/gvcn-ky","PRESIDENT",sign("PRESIDENT",1)).status()).isEqualTo(403);
        assertThat(call("POST",base+"/gvcn-ky","GVCN",version("GVCN")).status()).isEqualTo(400); // Missing geometry is rejected before dispatch.
        var c=version("GVCN").put("x",320).put("y",60).put("width",180).put("height",70);assertThat(call("POST",base+"/gvcn-ky","GVCN",c).status()).isEqualTo(409);
        assertThat(call("POST",base+"/gvcn-ky","HANDOVER",c).status()).isEqualTo(403);assertThat(notices()).isZero();
    }
    @Test void BB02_HTTP_02_previewBindsAndRejectsStaleContent()throws Exception{
        var old=version("PRESIDENT");var p=call("POST",base+"/xem-truoc-pdf","PRESIDENT",old);assertThat(p.status()).isEqualTo(200);pages=BienBanSigningPages(pdf(p.body().path("tepGoc"),"PRESIDENT"));
        assertThat(call("POST",base+"/xem-truoc-pdf","PRESIDENT",old).body().path("code").asText()).isEqualTo("VERSION_CONFLICT");
        String detailPath="/api/shcn/bien-ban-lop/theo-lich/"+schedule;var d=call("GET",detailPath,"PRESIDENT",null).body();var edit=json.createObjectNode();for(String key:List.of("version","tongSoSv","soSvCoMat","soSvVangMat","noiDung","kienNghiSinhVien","kienNghiGvcn"))edit.set(key,d.path(key).deepCopy());
        ((ObjectNode)edit.path("noiDung")).withObject("TRIEN_KHAI").put("NOI_DUNG","BB02 synthetic content changed after preview");assertThat(call("PUT",detailPath,"PRESIDENT",edit).status()).isEqualTo(200);
        assertThat(call("POST",base+"/lop-truong-ky","PRESIDENT",sign("PRESIDENT",1)).body().path("code").asText()).isEqualTo("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF");
        var renewed=call("POST",base+"/xem-truoc-pdf","PRESIDENT",version("PRESIDENT"));assertThat(renewed.status()).isEqualTo(200);pages=BienBanSigningPages(pdf(renewed.body().path("tepGoc"),"PRESIDENT"));
    }
    static int BienBanSigningPages(byte[] bytes){return pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningPdf.pages(bytes);}
    @Test void BB02_HTTP_03_firstReceiptSurvivesAtomicNotificationFailure()throws Exception{
        FAIL_NOTIFICATION.set(true);assertThat(call("POST",base+"/lop-truong-ky","PRESIDENT",sign("PRESIDENT",1)).status()).isEqualTo(202);
        await("PRESIDENT","CHO_LOP_TRUONG_KY",true);assertThat(FAIL_NOTIFICATION.get()).isFalse();assertThat(count("bien_nhan_ky")).isEqualTo(1);assertThat(count("tep_ket_qua_ky")).isZero();assertThat(notices()).isZero();assertThat(count("buoc_ky")).isEqualTo(2);
    }
    @Test void BB02_HTTP_04_reconcileFirstCreatesOneReminderToPinnedTeacher()throws Exception{
        assertThat(call("POST",base+"/doi-soat-ky","GVCN",version("GVCN")).status()).isEqualTo(403);
        assertThat(call("POST",base+"/doi-soat-ky","PRESIDENT",version("PRESIDENT")).status()).isEqualTo(202);await("GVCN","CHO_GVCN_KY",false);
        assertThat(count("bien_nhan_ky")).isEqualTo(1);assertThat(count("tep_ket_qua_ky")).isEqualTo(1);assertThat(count("lan_goi_dich_vu_ky")).isEqualTo(1);assertThat(notices()).isEqualTo(1);
        long pinned=jdbc.queryForObject("SELECT g.nguoi_dung_id FROM shcn.shcn_bien_ban_lop b JOIN shcn.shcn_lich_hop_lop l ON l.id=b.ma_lich_hop JOIN dbo.can_bo g ON g.ma_cb=l.ma_giao_vien COLLATE Latin1_General_100_BIN2 JOIN dbo.he_thong_ngoai h ON h.id=g.he_thong_nguon_id AND h.ma=? WHERE b.id=?",Long.class,required("SOURCE"),minutes);
        assertThat(jdbc.queryForList("SELECT r.nguoi_dung_id FROM dbo.nguoi_nhan_thong_bao r JOIN dbo.thong_bao t ON t.id=r.thong_bao_id WHERE t.loai_doi_tuong=N'shcn_bien_ban_lop' AND t.doi_tuong_id=?",Long.class,Long.toString(minutes))).containsExactly(pinned);
        var overlap=sign("GVCN",2).put("x",70);assertThat(call("POST",base+"/gvcn-ky","GVCN",overlap).body().path("code").asText()).isEqualTo("CA_GEOMETRY_OVERLAP");
        assertThat(call("POST",base+"/gvcn-ky","HANDOVER",sign("HANDOVER",2)).status()).isEqualTo(403);
    }
    @Test void BB02_HTTP_05_secondAuditFailurePreservesFirstAndResumesWithoutReSigning()throws Exception{
        FAIL_FINAL_AUDIT.set(true);assertThat(call("POST",base+"/gvcn-ky","GVCN",sign("GVCN",2)).status()).isEqualTo(202);await("GVCN","CHO_GVCN_KY",true);
        assertThat(FAIL_FINAL_AUDIT.get()).isFalse();assertThat(count("bien_nhan_ky")).isEqualTo(2);assertThat(count("tep_ket_qua_ky")).isEqualTo(1);
        assertThat(call("POST",base+"/doi-soat-ky","GVCN",version("GVCN")).status()).isEqualTo(202);await("GVCN","HOAN_TAT",false);
        assertThat(count("bien_nhan_ky")).isEqualTo(2);assertThat(count("tep_ket_qua_ky")).isEqualTo(2);assertThat(count("lan_goi_dich_vu_ky")).isEqualTo(2);assertThat(notices()).isEqualTo(1);
        var dossier=dossier("GVCN");byte[] first=pdf(dossier.path("tepSauBuoc1"),"GVCN"),last=pdf(dossier.path("tepHoanTat"),"GVCN");
        pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningPdf.verify(first,last,CaPdfPreflight.sha256(last),2);
        for(String actor:List.of("PRESIDENT","HANDOVER","FACULTY_SECRETARY","FACULTY_HEAD","SPECIALIST"))pdf(dossier.path("tepHoanTat"),actor);
        for(String actor:List.of("OTHER_PRESIDENT","OTHER_FACULTY","DENIED"))assertThat(raw("GET","/api/ctsv/tep/"+dossier.path("tepHoanTat").path("id").asText()+"/noi-dung",token(actor),null).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.buoc_ky WHERE yeu_cau_ky_id=? AND trang_thai=N'completed'",Long.class,request())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=? AND trang_thai_toan_ven=N'verified' AND trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'",Long.class,request())).isEqualTo(2);
    }
    @Test void BB02_HTTP_06_verifiedArtifactRemainsImmutable(){
        var tx=new TransactionTemplate(transactions);tx.executeWithoutResult(s->{s.setRollbackOnly();assertThatThrownBy(()->jdbc.update("UPDATE dbo.tep_ket_qua_ky SET loai_tep_ket_qua=N'final_signed_pdf' WHERE yeu_cau_ky_id=? AND loai_tep_ket_qua=N'step_signed_pdf'",request())).isInstanceOf(org.springframework.dao.DataAccessException.class);});
    }
}
