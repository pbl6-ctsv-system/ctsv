package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import pbl6.ctsv.shared.files.PrivateFileStorage;
import static org.assertj.core.api.Assertions.*;

/** Real Boot HTTPS, Auth, Foundation RBAC, JPA and SQL. Only private storage is an in-memory test double. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,TongHopHttpSupport.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.files.enabled=true","server.address=127.0.0.1"})
abstract class TongHopHttpSupport {
    static final String RUN=UUID.randomUUID().toString().replace("-","").substring(0,10),SOURCE="SYNTH_TONGHOP_"+RUN;
    static final TongHopTestKeys KEYS=new TongHopTestKeys();
    static final AtomicBoolean FAIL_AUDIT=new AtomicBoolean(),SEEDED=new AtomicBoolean();
    static final Map<String,byte[]> STORAGE=new ConcurrentHashMap<>();
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource tongHopSource()throws Exception{return TongHopTestDatabase.source();}
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){@Override public int update(String sql,Object...args){int n=super.update(sql,args);if(sql.contains("INSERT dbo.nhat_ky_thao_tac")&&FAIL_AUDIT.compareAndSet(true,false))super.execute("THROW 51998,'Synthetic approval audit failure',1");return n;}};}
        @Bean PrivateFileStorage syntheticStorage(){return new PrivateFileStorage(){
            public String cloud(){return "synthetic-tonghop";}
            public Asset upload(String key,Path file,long size){try{STORAGE.put(key,Files.readAllBytes(file));return new Asset(key,1);}catch(Exception e){throw new IllegalStateException(e);}}
            public void download(String id,Path target,long limit){try{byte[] value=STORAGE.get(id);if(value==null||value.length>limit)throw new IllegalStateException("Synthetic file unavailable");Files.write(target,value);}catch(java.io.IOException e){throw new IllegalStateException(e);}}
            public Optional<Asset> find(String key){return STORAGE.containsKey(key)?Optional.of(new Asset(key,1)):Optional.empty();}
        };}
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->SOURCE);r.add("ctsv.shcn.phan-cong-khoa.staff-mapping-verified",()->true);r.add("ctsv.shcn.phan-cong-khoa.staff-code-column",()->"MA_CB");r.add("ctsv.shcn.phan-cong-khoa.employment-statuses[0]",()->"SYNTH_ACTIVE");r.add("ctsv.shcn.phan-cong-khoa.employment-end-inclusive",()->true);r.add("ctsv.shcn.signing.enabled",()->true);r.add("ctsv.shcn.signing.mode",()->"PRODUCTION");r.add("ctsv.shcn.signing.provider-id",()->provider);r.add("ctsv.shcn.signing.category-id",()->"8ca7cfbc-5a41-40da-9e4e-cbe0555f67d0");}
    static long provider,facultyA,facultyB;
    static Actor cv,pp,bgh,head,headB,lecturer,mghp,admin;
    static final String A="A"+RUN,B="B"+RUN,L1="L1"+RUN,L2="RL"+RUN,GV="GV"+RUN;
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final ObjectMapper json=new ObjectMapper();
    HttpClient client;
    record Actor(long user,UUID account,String token){}
    record Reply(int status,JsonNode body,HttpHeaders headers){}
    @BeforeAll void setupBase(){
        client=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(10)).build();
        if(SEEDED.compareAndSet(false,true)){
            provider=id("INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong) VALUES(?,N'Synthetic SHCN source',N'SIS',1)",SOURCE);
            facultyA=id("INSERT dbo.don_vi(ma,ten,loai_don_vi,dang_hien_dien_nguon,he_thong_nguon_id,ma_bo_phan_nguon) VALUES(?,N'Khoa A',N'khoa',1,?,N'199')",A,provider);
            facultyB=id("INSERT dbo.don_vi(ma,ten,loai_don_vi,dang_hien_dien_nguon,he_thong_nguon_id,ma_bo_phan_nguon) VALUES(?,N'Khoa B',N'khoa',1,?,N'199')",B,provider);
            jdbc.update("INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id,he_thong_nguon_id,dang_hien_dien_nguon,hinh_thuc_dao_tao_nguon,lop_ghep_nguon) VALUES(?,N'Lớp thường',?,?,1,N'HT1',N'0'),(?,N'Lớp rèn luyện',?,?,1,N'HT1',N'1')",L1,facultyA,provider,L2,facultyB,provider);
            id("INSERT dbo.can_bo(ma_cb,ho_ten,he_thong_nguon_id,don_vi_nguon_id) VALUES(?,N'Giảng viên thử nghiệm A',?,?)",GV,provider,facultyA);
            id("INSERT dbo.can_bo(ma_cb,ho_ten,he_thong_nguon_id,don_vi_nguon_id) VALUES(?,N'Giảng viên thử nghiệm B',?,?)",GV+"B",provider,facultyB);
            cv=actor("shcn_chuyen_vien",null,"SHCN",List.of("read","prepare","submit"));pp=actor("shcn_pho_phong",null,"SHCN",List.of("read","confirm"));bgh=actor("shcn_pho_hieu_truong",null,"SHCN",List.of("read","sign"));
            head=actor("shcn_truong_khoa",facultyA,"SHCN",List.of());headB=actor("shcn_truong_khoa",facultyB,"SHCN",List.of());lecturer=actor("shcn_giang_vien",facultyA,"SHCN",List.of());mghp=actor("mghp_pho_phong",null,"MGHP",List.of());admin=actor("AUTH_ADMIN",null,"CTSV",List.of());
        }
    }
    long id(String sql,Object...args){return jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args);}
    Actor actor(String role,Long unit,String module,List<String> permissions){
        // Existing catalog mappings remain intact; all accounts and grants belong to this test run.
        String username="tonghop-"+UUID.randomUUID();UUID account=UUID.randomUUID();
        jdbc.update("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash) VALUES(?,?,?,?)",account.toString(),username,username,new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16,32,1,19456,2).encode(UUID.randomUUID().toString()));
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'",account.toString());
        long user=id("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,N'Synthetic SHCN actor',1)",username+"@example.invalid");
        jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())",user,TongHopTestKeys.ISSUER,account.toString());
        jdbc.update("IF NOT EXISTS(SELECT 1 FROM dbo.vai_tro WHERE ma=?) INSERT dbo.vai_tro(ma,ten,dang_hoat_dong) VALUES(?,?,1)",role,role,role);
        jdbc.update("IF NOT EXISTS(SELECT 1 FROM dbo.VaiTro WHERE MaVaiTro=?) INSERT dbo.VaiTro(MaVaiTro,TenVaiTro,TrangThai) VALUES(?,?,1)",role,role,role);
        long fid=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=?",Long.class,role),aid=jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=?",Long.class,role);
        jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id) VALUES(?,?,?,?)",user,fid,module,unit);
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(?,?)",account.toString(),aid);
        for(String suffix:permissions){String capability="shcn.phanCongTongHop."+suffix;Long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.VaiTro_ChucNang e JOIN dbo.ChucNang c ON c.ID=e.ChucNangID WHERE e.VaiTroID=? AND c.MaChucNang=?",Long.class,aid,capability);assertThat(count).as("V70 catalog must contain "+capability).isEqualTo(1);}
        return new Actor(user,account,KEYS.token(account,0,Instant.now()));
    }
    String year(){
        String y="Y"+UUID.randomUUID().toString().substring(0,12);
        jdbc.update("INSERT dbo.hoc_ky(ma,ten,he_thong_nguon_id,nam_hoc_nguon,dang_hien_dien_nguon) VALUES(?,N'Synthetic semester',?,?,1)",y,provider,y);
        pbl6.ctsv.shcn.SemesterRosterFixture.addMembers(jdbc,provider,y);
        return y;
    }
    long facultyDraft(String faculty,String year,String cls){
        long root=id("INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,trang_thai,hieu_luc_tu,ma_nguoi_lap,ngay_tao,ngay_cap_nhat) VALUES(?,?,1,'NHAP',SYSUTCDATETIME(),?,SYSUTCDATETIME(),SYSUTCDATETIME())",faculty,year,head.account().toString());
        jdbc.update("INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ngay_tao,ngay_cap_nhat) VALUES(?,?,?,SYSUTCDATETIME(),SYSUTCDATETIME())",root,cls,B.equals(faculty)?GV+"B":GV);return root;
    }
    void sendFaculty(long id){jdbc.update("DECLARE @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'); UPDATE shcn.shcn_danh_sach_phan_cong_khoa SET trang_thai='DA_GUI_CHUYEN_VIEN',ngay_gui_chuyen_vien=@now,hieu_luc_tu=@now,ngay_cap_nhat=@now WHERE id=?",id);}
    Reply call(String method,String path,Actor actor,JsonNode body)throws Exception{
        return callPath(method,"/api/shcn/phan-cong-tong-hop"+path,actor,body);
    }
    Reply callPath(String method,String path,Actor actor,JsonNode body)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(30));if(actor!=null)request.header("Authorization","Bearer "+actor.token());if(body!=null)request.header("Content-Type","application/json");
        var response=client.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body),StandardCharsets.UTF_8)).build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(),response.body().isBlank()?NullNode.getInstance():json.readTree(response.body()),response.headers());
    }
    JsonNode ok(Reply reply,int expected){assertThat(reply.status()).as(reply.body().toString()).isEqualTo(expected);return reply.body();}
    void error(Reply reply,int status,String code){ok(reply,status);assertThat(reply.body().path("code").asText()).isEqualTo(code);for(String key:List.of("type","title","status","detail","instance","traceId"))assertThat(reply.body().hasNonNull(key)).as(key).isTrue();}
    ObjectNode command(JsonNode root){return json.createObjectNode().put("expectedVersion",root.path("version").asText());}
    String at(JsonNode root){return "/"+root.path("id").asText();}
    JsonNode draft(String year)throws Exception{return ok(call("POST","",cv,json.createObjectNode().put("namHoc",year)),201);}
    JsonNode preview(JsonNode root)throws Exception{return ok(call("POST",at(root)+"/xem-truoc-pdf",cv,command(root)),200);}
    JsonNode submitted()throws Exception{String year=year();sendFaculty(facultyDraft(A,year,L1));sendFaculty(facultyDraft(B,year,L2));var root=preview(draft(year));return ok(call("POST",at(root)+"/trinh-pho-phong",cv,command(root)),200);}
    long count(String table,String where,Object...args){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM "+table+" WHERE "+where,Long.class,args);}
}
