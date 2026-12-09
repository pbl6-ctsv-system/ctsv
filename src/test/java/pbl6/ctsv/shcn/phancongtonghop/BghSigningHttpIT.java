package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.signing.TongHopSigningInitRepository;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.PreparedPlan;
import static org.assertj.core.api.Assertions.*;

/** BGH-HTTP: Boot HTTPS/Auth/Foundation/JPA/SQL REAL; CA loopback and private storage are test doubles.
 * Requires the separately owner-authorized BGH DB. Never run against DEV or an older CV/PP test DB. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={pbl6.ctsv.CtsvApplication.class,BghSigningHttpIT.Database.class},properties={
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","ctsv.auth.enabled=true","ctsv.auth.bootstrap-enabled=false",
    "ctsv.foundation.enabled=true","ctsv.shcn.persistence.enabled=true","ctsv.files.enabled=true","ca-dut.enabled=false","server.address=127.0.0.1"})
class BghSigningHttpIT {
    static final String RUN=UUID.randomUUID().toString().substring(0,8),SOURCE="SYNTH_BGH_"+RUN;
    static final TongHopTestKeys KEYS=new TongHopTestKeys();
    static final AtomicBoolean FAIL_STORAGE_AFTER_UPLOAD=new AtomicBoolean(),FAIL_COMPLETION_AUDIT=new AtomicBoolean();
    static final Map<String,byte[]> STORAGE=new ConcurrentHashMap<>();
    static long provider;
    @TestConfiguration(proxyBeanMethods=false) static class Database {
        @Bean DataSource bghSource()throws Exception{return BghSigningTestDatabase.source();}
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds){@Override public int update(String sql,Object...args){int result=super.update(sql,args);if(sql.contains("INSERT dbo.nhat_ky_thao_tac")&&Arrays.asList(args).contains("SHCN_TONG_HOP_BGH_SIGN_COMPLETED")&&FAIL_COMPLETION_AUDIT.compareAndSet(true,false))super.execute("THROW 51997,'Synthetic BGH audit fault',1");return result;}};}
        @Bean(destroyMethod="close") BghCaLoopback bghLoopback()throws Exception{return new BghCaLoopback();}
        @Bean(destroyMethod="close") CaDutClient bghCaClient(BghCaLoopback server){return server.client();}
        @Bean PrivateFileStorage bghPrivateStorage(){return new PrivateFileStorage(){
            public String cloud(){return "synthetic-bgh-"+RUN;}
            public Asset upload(String key,Path file,long size){try{STORAGE.put(key,Files.readAllBytes(file));}catch(java.io.IOException e){throw FileProblem.unavailable();}if(FAIL_STORAGE_AFTER_UPLOAD.compareAndSet(true,false))throw FileProblem.unavailable();return new Asset(key,1);}
            public void download(String id,Path target,long limit){try{byte[] bytes=STORAGE.get(id);if(bytes==null||bytes.length>limit)throw FileProblem.unavailable();Files.write(target,bytes);}catch(java.io.IOException e){throw FileProblem.unavailable();}}
            public Optional<Asset> find(String key){return STORAGE.containsKey(key)?Optional.of(new Asset(key,1)):Optional.empty();}
        };}
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        KEYS.properties(r);r.add("ctsv.shcn.phan-cong-khoa.source-code",()->SOURCE);r.add("ctsv.shcn.phan-cong-khoa.staff-mapping-verified",()->true);r.add("ctsv.shcn.phan-cong-khoa.staff-code-column",()->"MA_CB");r.add("ctsv.shcn.phan-cong-khoa.employment-statuses[0]",()->"SYNTH_ACTIVE");r.add("ctsv.shcn.phan-cong-khoa.employment-end-inclusive",()->true);
        r.add("ctsv.shcn.signing.enabled",()->true);r.add("ctsv.shcn.signing.mode",()->"TEST");r.add("ctsv.shcn.signing.provider-id",()->provider);r.add("ctsv.shcn.signing.category-id",()->BghSigningServiceTest.CATEGORY.toString());r.add("ctsv.shcn.signing.test-signer-email",()->BghCaLoopback.EMAIL);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManagedFiles files;
    @Autowired PhanCongTongHopRepository roots;
    @Autowired TongHopSigningInitRepository init;
    @Autowired PlatformTransactionManager manager;
    @Autowired BghCaLoopback ca;
    final ObjectMapper json=new ObjectMapper();
    HttpClient http;
    Actor cv,pp,bgh;
    List<Actor> forbidden;
    record Actor(long user,UUID account,String token){}
    record Reply(int status,JsonNode body){}
    @BeforeAll void setup(){
        http=HttpClient.newBuilder().sslContext(KEYS.tls).connectTimeout(Duration.ofSeconds(10)).build();
        provider=insert("INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong) VALUES(?,N'Synthetic BGH CA provider',N'CA',1)",SOURCE);
        cv=actor("shcn_chuyen_vien","SHCN");pp=actor("shcn_pho_phong","SHCN");bgh=actor("shcn_pho_hieu_truong","SHCN");
        forbidden=List.of(cv,pp,actor("shcn_truong_khoa","SHCN"),actor("shcn_giang_vien","SHCN"),actor("mghp_pho_hieu_truong","MGHP"));
        // These reads use a different SQL connection while CA is handling POST, proving the intent is already committed.
        ca.before=phase->assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WHERE phien_ban_adapter=N'ctsv-shcn-bgh-pc-v1' AND giai_doan_xu_ly=?",Long.class,phase)).isGreaterThan(0);
    }
    long insert(String sql,Object...args){return Objects.requireNonNull(jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args));}
    Actor actor(String role,String module){
        UUID account=UUID.randomUUID();String name="bgh-"+UUID.randomUUID();
        jdbc.update("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash) VALUES(?,?,?,?)",account.toString(),name,name,new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16,32,1,19456,2).encode(UUID.randomUUID().toString()));
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro IN(N'CTSV_USER',?)",account.toString(),role);
        long user=insert("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,N'Synthetic BGH actor',1)",name+"@example.invalid");
        jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())",user,TongHopTestKeys.ISSUER,account.toString());
        assertThat(jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id) SELECT ?,id,?,NULL FROM dbo.vai_tro WHERE ma=?",user,module,role)).isEqualTo(1);
        return new Actor(user,account,KEYS.token(account,0,Instant.now()));
    }
    String year(String prefix){return prefix+"-"+UUID.randomUUID().toString().substring(0,8);}
    long prepared(String year)throws Exception{
        byte[] bytes=BghSigningServiceTest.pdf();var file=files.store(UUID.randomUUID(),cv.user(),bytes,"synthetic-tong-hop.pdf");
        return Objects.requireNonNull(new TransactionTemplate(manager).execute(s->{
            var now=OffsetDateTime.now(ZoneOffset.UTC);var root=roots.create(DanhSachPhanCongTongHop.nhap(year,null,roots.nextVersion(year),null,cv.account().toString(),null,now));
            long id=root.getId();var code=roots.createDocument(root,cv.user(),file.id(),CaPdfPreflight.sha256(bytes),now);roots.submit(id,root.getPhienBanGhi(),code,now);
            root=roots.lock(id).orElseThrow();var doc=roots.document(root).orElseThrow();roots.review(doc.versionId(),pp.user(),true,null,now);
            init.prepare(doc.versionId(),pp.user(),new PreparedPlan("TEST",provider,BghSigningServiceTest.CATEGORY),now);roots.approve(id,root.getPhienBanGhi(),pp.account().toString(),true,null,now);return id;
        }));
    }
    Reply call(String method,long id,String action,Actor actor,JsonNode body)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+"/api/shcn/phan-cong-tong-hop/"+id+action)).timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+actor.token());
        if(body!=null)request.header("Content-Type","application/json");var reply=http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(reply.statusCode(),json.readTree(reply.body()));
    }
    JsonNode ok(Reply reply,int status){assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);return reply.body();}
    JsonNode dossier(long id)throws Exception{return ok(call("GET",id,"/ho-so-ky",bgh,null),200);}
    JsonNode signBody(JsonNode dossier){var result=json.createObjectNode().put("expectedVersion",dossier.path("version").asText());result.set("geometry",json.valueToTree(Map.of("page",1,"x",20,"y",30,"width",200,"height",60)));return result;}
    void sign(long id)throws Exception{ok(call("POST",id,"/ky-so",bgh,signBody(dossier(id))),202);}
    JsonNode await(long id,String status)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);JsonNode last=null;
        do{last=dossier(id);if(status.equals(last.path("yeuCauKy").path("status").asText())){assertThat(ca.failure.get()).isNull();return last;}Thread.sleep(50);}while(System.nanoTime()<deadline);
        throw new AssertionError("BGH request did not reach "+status+": "+last);
    }
    String state(long id){return jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?",String.class,id);}
    long count(String table,String where,Object...args){return Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM "+table+" WHERE "+where,Long.class,args));}
    @Test void activatesAndReplacesOnlySameYearAndSchoolReadersCanDownload()throws Exception{
        String year=year("2026-2027");long first=prepared(year);sign(first);var v1=await(first,"completed");assertThat(state(first)).isEqualTo("CO_HIEU_LUC");
        assertThat(jdbc.queryForObject("SELECT ngay_co_hieu_luc FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?",OffsetDateTime.class,first)).isNotNull();
        long request=Long.parseLong(v1.path("yeuCauKy").path("id").asText());assertThat(count("dbo.tep_ket_qua_ky","yeu_cau_ky_id=? AND trang_thai_toan_ven=N'verified' AND trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'",request)).isEqualTo(1);
        long second=prepared(year);sign(second);await(second,"completed");assertThat(state(first)).isEqualTo("DA_THAY_THE");assertThat(state(second)).isEqualTo("CO_HIEU_LUC");
        long nextYear=prepared(year("2027-2028"));sign(nextYear);await(nextYear,"completed");assertThat(state(second)).isEqualTo("CO_HIEU_LUC");
        for(Actor actor:List.of(cv,pp,bgh)){
            var view=ok(call("GET",first,"/ho-so-ky",actor,null),200);String file=view.path("tepDaKy").path("id").asText();
            var response=http.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+"/api/ctsv/tep/"+file+"/noi-dung")).header("Authorization","Bearer "+actor.token()).build(),HttpResponse.BodyHandlers.ofByteArray());
            assertThat(response.statusCode()).isEqualTo(200);assertThat(CaPdfPreflight.sha256(response.body())).isEqualTo(view.path("tepDaKy").path("sha256").asText());
        }
    }
    @Test void storageFailureRequiresReconciliationAndNeverRepeatsCaSign()throws Exception{recoverFault(false);}
    @Test void auditFaultRollsBackArtifactAndBothRootsThenAdoptsCommittedOutput()throws Exception{recoverFault(true);}
    void recoverFault(boolean audit)throws Exception{
        String year=year("2026-2027");long old=prepared(year);sign(old);await(old,"completed");long next=prepared(year);
        if(audit)FAIL_COMPLETION_AUDIT.set(true);else FAIL_STORAGE_AFTER_UPLOAD.set(true);
        int signs=ca.signs.get();sign(next);var failed=await(next,"failed");assertThat(state(old)).isEqualTo("CO_HIEU_LUC");assertThat(state(next)).isEqualTo("CHO_BGH_KY");
        long request=Long.parseLong(failed.path("yeuCauKy").path("id").asText());assertThat(count("dbo.bien_nhan_ky","yeu_cau_ky_id=?",request)).isEqualTo(1);assertThat(count("dbo.tep_ket_qua_ky","yeu_cau_ky_id=?",request)).isZero();assertThat(ca.signs.get()).isEqualTo(signs+1);
        int downloads=ca.downloads.get();var body=json.createObjectNode().put("expectedVersion",failed.path("version").asText()).put("reason","Khôi phục sau lỗi synthetic");ok(call("POST",next,"/ky-so/doi-soat",bgh,body),202);await(next,"completed");
        assertThat(state(old)).isEqualTo("DA_THAY_THE");assertThat(state(next)).isEqualTo("CO_HIEU_LUC");assertThat(ca.signs.get()).isEqualTo(signs+1);if(audit)assertThat(ca.downloads.get()).isEqualTo(downloads);
    }
    @Test void forbiddenRolesCannotSignOrReconcileEvenMalformedBody()throws Exception{
        long id=prepared(year("2026-2027"));int posts=ca.signs.get();for(Actor actor:forbidden)for(String route:List.of("/ky-so","/ky-so/doi-soat"))assertThat(ok(call("POST",id,route,actor,json.createObjectNode()),403).path("code").asText()).isEqualTo("FORBIDDEN");assertThat(ca.signs.get()).isEqualTo(posts);assertThat(state(id)).isEqualTo("CHO_BGH_KY");
    }
    @Test void concurrentConfirmationHasOneAcceptedCommandAndOneCaSignature()throws Exception{
        long id=prepared(year("2026-2027"));var body=signBody(dossier(id));int signs=ca.signs.get();
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<Reply> command=()->call("POST",id,"/ky-so",bgh,body);var a=pool.submit(command);var b=pool.submit(command);
            assertThat(List.of(a.get(25,TimeUnit.SECONDS).status(),b.get(25,TimeUnit.SECONDS).status())).containsExactlyInAnyOrder(202,409);
        }await(id,"completed");assertThat(ca.signs.get()).isEqualTo(signs+1);
    }
}
