package pbl6.ctsv.shcn.kiennghi;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

/** Opt-in REAL HTTPS/Auth/Foundation/JPA/SQL Server. Uses pre-provisioned synthetic fixtures only.
 * No migration, reset, cleanup, role or Foundation writes. Retain state for investigation on failure.
 */
@EnabledIfSystemProperty(named="shcn.test.enabled",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,KienNghiHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.shcn.signing.enabled=false","ctsv.files.enabled=false","server.address=127.0.0.1"})
class KienNghiHttpIT {
    static final KienNghiTestKeys KEYS=new KienNghiTestKeys();
    static final AtomicBoolean FAIL_AUDIT=new AtomicBoolean();
    static String required(String key){String v=System.getenv("SHCN_KN01_TEST_"+key);if(v==null || v.isBlank())throw new IllegalStateException("Explicit KN01 fixture variable required: "+key);return v;}
    static long fixtureId(String key){long v=Long.parseLong(required(key));if(v<=0)throw new IllegalStateException("Positive KN01 fixture ID required");return v;}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->required("SOURCE"));}
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource kn01Source(){
            String name=required("DATABASE"),port=System.getenv("P00_SQL_PORT");
            if(!Boolean.getBoolean("shcn.test.enabled") || !name.matches("ctsv_shcn_kn01_test_[A-Za-z0-9_]+") || port==null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port)>65535)
                throw new IllegalStateException("Explicit KN01 DB and SQL port required; DEV forbidden");
            var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
            var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";loginTimeout=5;socketTimeout=30000",p);
            var jdbc=new JdbcTemplate(ds);var target=jdbc.queryForMap("""
                SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
                  CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,
                  (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_kn01_owner') marker
                FROM sys.databases WHERE database_id=DB_ID()
                """);
            assertThat(target).containsEntry("dbname",name).containsEntry("instance_name","DEV2022").containsEntry("owned",1)
                .containsEntry("compatibility_level",160).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","SHCN-KN-01");
            var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){
            @Override public int update(String sql,Object...args){
                int count=super.update(sql,args);
                if(sql.contains("INSERT dbo.nhat_ky_thao_tac") && sql.contains("shcn_kien_nghi") && FAIL_AUDIT.compareAndSet(true,false))throw new IllegalStateException("KN01 synthetic audit fault");return count;
            }
        };}
    }
    @Autowired JdbcTemplate jdbc;@LocalServerPort int port;
    final ObjectMapper json=new ObjectMapper();final Map<String,String> tokens=new HashMap<>();
    HttpClient client;long dot,first,second,hidden,pending,other;List<Map<String,Object>> originalContent;
    String root(){return "/api/shcn/dot-sinh-hoat/"+dot;}
    String kn(){return root()+"/kien-nghi";}
    @BeforeAll void fixtures(){
        dot=fixtureId("DOT");first=fixtureId("FIRST");second=fixtureId("SECOND");hidden=fixtureId("HIDDEN");pending=fixtureId("PENDING");other=fixtureId("OTHER_ROUND");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("DA_PHAT_HANH");
        for(long id:List.of(first,second)){
            var row=jdbc.queryForMap("SELECT k.ma_dot,k.loai_ban_ghi,k.duoc_chon_gui_ctsv,k.ma_khoa,k.trang_thai_phan_loai,b.trang_thai FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE k.id=?",id);
            assertThat(((Number)row.get("ma_dot")).longValue()).isEqualTo(dot);assertThat(row).containsEntry("loai_ban_ghi","GOC").containsEntry("duoc_chon_gui_ctsv",true).containsEntry("trang_thai_phan_loai","CHUA_PHAN_LOAI").containsEntry("trang_thai","HOAN_TAT_DA_GUI_CTSV");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT ma_khoa) FROM shcn.shcn_kien_nghi WHERE id IN(?,?)",Integer.class,first,second)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT duoc_chon_gui_ctsv FROM shcn.shcn_kien_nghi WHERE id=? AND ma_dot=?",Boolean.class,hidden,dot)).isFalse();
        assertThat(jdbc.queryForObject("SELECT b.trang_thai FROM shcn.shcn_kien_nghi k JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa WHERE k.id=? AND k.ma_dot=?",String.class,pending,dot)).isNotEqualTo("HOAN_TAT_DA_GUI_CTSV");
        assertThat(jdbc.queryForObject("SELECT ma_dot FROM shcn.shcn_kien_nghi WHERE id=?",Long.class,other)).isNotEqualTo(dot);
        originalContent=fingerprint();client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(5)).build();
        for(String role:List.of("SPECIALIST","SECRETARY","HEAD","DEPUTY","LECTURER","PRESIDENT"))token(role);
    }
    String token(String role){return tokens.computeIfAbsent(role,key->{var a=jdbc.queryForMap("SELECT ID,PhienBanToken FROM dbo.TaiKhoan WHERE TenDangNhap=? AND TrangThai=1",required(key));return KEYS.token(UUID.fromString(a.get("ID").toString()),((Number)a.get("PhienBanToken")).longValue());});}
    HttpResponse<byte[]> raw(String method,String path,String role,JsonNode body)throws Exception{
        var r=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(45)).header("X-CSRF-Protection","1");
        if(role!=null)r.header("Authorization","Bearer "+token(role));if(body!=null)r.header("Content-Type","application/json");
        var result=client.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertThat(result.headers().firstValue("Cache-Control").orElse("")).contains("no-store");return result;
    }
    JsonNode ok(String method,String path,JsonNode body,int status)throws Exception{var r=raw(method,path,"SPECIALIST",body);assertThat(r.statusCode()).isEqualTo(status);return json.readTree(r.body());}
    ObjectNode assign(List<Long> ids,String...units){var n=json.createObjectNode();n.set("kienNghiIds",json.valueToTree(ids.stream().map(Object::toString).toList()));n.set("dsMaDonVi",json.valueToTree(units));return n;}
    ObjectNode merge(long a,long b){var n=json.createObjectNode().put("noiDungTongHop","Kiến nghị tổng hợp synthetic");n.set("kienNghiGocIds",json.valueToTree(List.of(Long.toString(a),Long.toString(b))));n.set("dsMaDonVi",json.valueToTree(List.of("115","105")));return n;}
    List<Map<String,Object>> fingerprint(){return jdbc.queryForList("SELECT id,ma_dot,ma_bien_ban,ma_khoa,loai_nguoi_de_xuat,noi_dung,ngay_tao FROM shcn.shcn_kien_nghi WHERE id IN(?,?) ORDER BY id",first,second);}
    List<Map<String,Object>> classification(){return jdbc.queryForList("SELECT id,ds_ma_don_vi_lien_quan,trang_thai_phan_loai,ma_kien_nghi_tong_hop FROM shcn.shcn_kien_nghi WHERE id IN(?,?) ORDER BY id",first,second);}
    @Test void KN01_HTTP_01_unitsReceiptsBoundaryAndNegativeRoles()throws Exception{
        var rounds=ok("GET","/api/shcn/tra-cuu/dot-da-phat-hanh",null,200);
        var expected=jdbc.query("""
            SELECT d.id,d.ten_dot FROM shcn.shcn_dot_sinh_hoat d
            WHERE d.trang_thai='DA_PHAT_HANH' AND d.ma_hoc_ky IN (
                SELECT h.ma FROM dbo.hoc_ky h JOIN dbo.he_thong_ngoai s ON s.id=h.he_thong_nguon_id
                WHERE s.ma=? AND h.dang_hien_dien_nguon=1)
            ORDER BY d.id DESC
            """,(r,n)->Map.of("id",r.getString(1),"tenDot",r.getString(2)),required("SOURCE"));
        assertThat(expected).anyMatch(item->item.get("id").equals(Long.toString(dot)));
        assertThat(rounds).isEqualTo(json.valueToTree(Map.of("items",expected)));
        var hiddenRounds=jdbc.queryForList("""
            SELECT TOP (1) id FROM shcn.shcn_dot_sinh_hoat WHERE trang_thai<>'DA_PHAT_HANH' ORDER BY id DESC
            """,Long.class);
        assertThat(hiddenRounds).as("Provide an unpublished round in the isolated fixture").isNotEmpty();
        ok("GET","/api/shcn/dot-sinh-hoat/"+hiddenRounds.getFirst()+"/kien-nghi",null,404);
        var lookup=ok("GET","/api/shcn/tra-cuu/don-vi-xu-ly",null,200);var codes=new ArrayList<String>();lookup.path("items").forEach(u->codes.add(u.path("ma").asText()));
        assertThat(codes).contains("115","105").doesNotContain("305","108");
        for(var unit:lookup.path("items")){
            var row=jdbc.queryForMap("SELECT ma_bo_phan_nguon,is_us_nguon,luu_tru_nguon,dang_hien_dien_nguon FROM dbo.don_vi d JOIN dbo.he_thong_ngoai s ON s.id=d.he_thong_nguon_id WHERE s.ma=? AND d.ma=?",required("SOURCE"),unit.path("ma").asText());
            assertThat(row.get("ma_bo_phan_nguon")).isIn("100","199");assertThat(row.get("is_us_nguon")).isIn("1","2");assertThat(row.get("luu_tru_nguon")).isNotEqualTo("1");
            assertThat(row.get("dang_hien_dien_nguon")).isEqualTo(true);
        }
        var list=ok("GET",kn()+"?size=100",null,200);var visible=new ArrayList<String>();list.path("items").forEach(k->visible.add(k.path("id").asText()));
        assertThat(visible).contains(Long.toString(first),Long.toString(second)).doesNotContain(Long.toString(hidden),Long.toString(pending));
        var receipts=ok("GET",root()+"/tiep-nhan-bao-cao-khoa",null,200);assertThat(receipts.path("tongSoKhoa").asInt()).isGreaterThanOrEqualTo(3);
        for(var row:receipts.path("items"))if(!"HOAN_TAT_DA_GUI_CTSV".equals(row.path("trangThai").asText())){
            assertThat(row.path("ngayGuiCtsv").isNull()).isTrue();assertThat(row.path("tepPdfDaKyId").isNull()).isTrue();assertThat(row.path("soKienNghiGuiCtsv").asLong()).isZero();
        }
        var routes=List.of(new String[]{"GET","/api/shcn/tra-cuu/dot-da-phat-hanh"},new String[]{"GET",kn()},new String[]{"GET",root()+"/tiep-nhan-bao-cao-khoa"},new String[]{"GET","/api/shcn/tra-cuu/don-vi-xu-ly"},new String[]{"PUT",kn()+"/gan-don-vi"},new String[]{"POST",kn()+"/gop"},new String[]{"PATCH",kn()+"/1"},new String[]{"POST",kn()+"/1/tach-gop"},new String[]{"GET",kn()+"/xuat-excel"});
        var before=classification();
        for(var route:routes){assertThat(raw(route[0],route[1],null,null).statusCode()).isEqualTo(401);for(String role:List.of("SECRETARY","HEAD","DEPUTY","LECTURER","PRESIDENT"))assertThat(raw(route[0],route[1],role,null).statusCode()).isEqualTo(403);}
        assertThat(classification()).isEqualTo(before);
    }
    @Test void KN01_HTTP_02_atomicAssignRollbackMergeRaceExcelAndSplit()throws Exception{
        var before=classification();
        for(long denied:List.of(hidden,pending,other))assertThat(raw("PUT",kn()+"/gan-don-vi","SPECIALIST",assign(List.of(first,denied),"115")).statusCode()).isEqualTo(404);
        assertThat(classification()).isEqualTo(before);
        assertThat(raw("POST",kn()+"/gop","SPECIALIST",merge(first,other)).statusCode()).isEqualTo(409);
        for(String invalid:List.of("305","108","fictional"))assertThat(raw("PUT",kn()+"/gan-don-vi","SPECIALIST",assign(List.of(first),invalid)).statusCode()).isEqualTo(400);
        FAIL_AUDIT.set(true);assertThat(raw("PUT",kn()+"/gan-don-vi","SPECIALIST",assign(List.of(first,second),"115")).statusCode()).isEqualTo(500);assertThat(classification()).isEqualTo(before);
        ok("PUT",kn()+"/gan-don-vi",assign(List.of(first,second),"115","105"),200);
        var filtered=ok("GET",kn()+"?maDonVi=105&size=100",null,200);assertThat(filtered.path("items").size()).isEqualTo(2);
        assertThat(ok("GET",kn()+"?maDonVi=05",null,200).path("items").isEmpty()).isTrue();
        long parent;
        try(var executor=Executors.newFixedThreadPool(2)){
            var a=executor.submit(()->raw("POST",kn()+"/gop","SPECIALIST",merge(first,second)));
            var b=executor.submit(()->raw("POST",kn()+"/gop","SPECIALIST",merge(first,second)));
            var ra=a.get(60,TimeUnit.SECONDS);var rb=b.get(60,TimeUnit.SECONDS);
            assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(201,409);
            parent=json.readTree((ra.statusCode()==201?ra:rb).body()).path("id").asLong();
        }
        var merged=ok("GET",kn()+"?maDonVi=105",null,200);assertThat(merged.path("items").size()).isOne();assertThat(merged.path("items").get(0).path("nguon").size()).isEqualTo(2);
        var download=raw("GET",kn()+"/xuat-excel?maDonVi=105","SPECIALIST",null);assertThat(download.statusCode()).isEqualTo(200);
        try(var w=new XSSFWorkbook(new ByteArrayInputStream(download.body()))){assertThat(w.getNumberOfSheets()).isEqualTo(2);assertThat(w.getSheetAt(0).getLastRowNum()).isOne();assertThat(w.getSheetAt(0).getRow(1).getCell(5).getStringCellValue()).isEqualTo("P. Đào tạo và BĐCL, K. Điện");assertThat(w.getSheetAt(1).getLastRowNum()).isEqualTo(2);}
        assertThat(raw("POST",kn()+"/gop","SPECIALIST",merge(parent,first)).statusCode()).isEqualTo(409);
        ok("PATCH",kn()+"/"+parent,json.createObjectNode().put("noiDungTongHop","Tổng hợp đã sửa"),200);
        ok("POST",kn()+"/"+parent+"/tach-gop",json.createObjectNode(),200);
        assertThat(fingerprint()).isEqualTo(originalContent);assertThat(classification()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_kien_nghi WHERE id=?",Long.class,parent)).isZero();
    }
}
