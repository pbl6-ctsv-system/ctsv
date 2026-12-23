package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import pbl6.ctsv.mghp.application.EvidenceLifecycleDatabase;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import static org.assertj.core.api.Assertions.*;


/** Real HTTPS, JWT/AUTH11, JPA and guarded SQL Server. No API/storage/provider response stubs. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 classes={EvidenceLifecycleHttpIT.Config.class},
 properties={"ctsv.auth.enabled=true","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true",
 "ctsv.mghp.applications.enabled=true","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="el.test.enabled",matches="true")
class EvidenceLifecycleHttpIT {
 static final ObjectMapper JSON=new ObjectMapper();
 static final Instant NOW=Instant.parse("2026-11-20T02:00:00Z");
 static final AtomicReference<Instant> TIME=new AtomicReference<>(NOW);
 static final String BASE="/api/ctsv/mghp/dot-xet";
 static final String PASSWORD="SYNTHETIC Timeline "+UUID.randomUUID();
 @Configuration(proxyBeanMethods=false)
 @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},
  excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),
   @ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {
  @Bean DataSource timelineSource() throws Exception {return Boolean.getBoolean("dr.test.enabled")?pbl6.ctsv.mghp.application.DeferredReviewDatabase.migrate():EvidenceLifecycleDatabase.migrate();}
  @Bean @Primary Clock timelineClock(){return new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return TIME.get();}};}
 }
 @DynamicPropertySource static void configuration(DynamicPropertyRegistry r)throws Exception {AuthHttpIT.configuration(r);}
 @LocalServerPort int port;
 @Autowired JdbcTemplate jdbc;
 @Autowired pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess reviewSources;
 @Autowired org.springframework.transaction.PlatformTransactionManager manager;
 String cvToken,svToken,adminToken,cvName,svName,adminName;long actor,semester,policy,svUser,adminUser,requirement,criterion;
 HttpClient transport;

 record Reply(int status,HttpHeaders headers,String body){
  Reply expect(int code){assertThat(status).as("HTTP response %s",body).isEqualTo(code);return this;}
  JsonNode json()throws Exception{return JSON.readTree(body);}
  String tag(){return headers.firstValue("ETag").orElseThrow();}
 }
 Reply send(String method,String path,Object body,String token,String tag)throws Exception{
  var b=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(20));
  if(token!=null)b.header("Authorization","Bearer "+token);if(tag!=null)b.header("If-Match",tag);
  if(body!=null)b.header("Content-Type","application/json");
  if(path.startsWith("/api/xac-thuc/"))b.header("Origin",AuthHttpIT.ORIGIN).header("X-CSRF-Protection","1");
  b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
  var r=transport.send(b.build(),HttpResponse.BodyHandlers.ofString());return new Reply(r.statusCode(),r.headers(),r.body());
 }
 long id(String sql,Object...args){return jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args);}
 String[] identity(String kind)throws Exception{
  UUID account=UUID.randomUUID();String name="timeline."+account;
  if(kind.equals("cv"))cvName=name;else if(kind.equals("sv"))svName=name;else if(kind.equals("admin"))adminName=name;
  var created=NOW.atOffset(ZoneOffset.UTC);
  jdbc.update("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,ThoiDiemTao,ThoiDiemCapNhat) VALUES(?,?,?,?,?,?)",account.toString(),name,name,new AuthCredentials().hash(PASSWORD),created,created);
  jdbc.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'",account.toString());
  if(kind.equals("admin"))jdbc.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",account.toString());
  long user=id("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,?,1)",name+"@example.invalid",kind.equals("cv")?"Chuyên viên học phí thử nghiệm":"Người dùng thử nghiệm");
  jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())",user,"https://auth.ctsv.test",account.toString());
  if(kind.equals("cv"))jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he) SELECT ?,id,N'MGHP' FROM dbo.vai_tro WHERE ma=N'mghp_chuyen_vien'",user);
  if(kind.equals("sv"))id("INSERT dbo.sinh_vien(mssv,ho_ten,nguoi_dung_id) VALUES(?,N'Sinh viên lịch trình thử nghiệm',?)",name,user);
  var login=send("POST","/api/xac-thuc/dang-nhap",Map.of("username",name,"password",PASSWORD),null,null).expect(200);
  return new String[]{Long.toString(user),login.json().path("accessToken").asText()};
 }

 @BeforeAll void fixture()throws Exception{
  transport=HttpClient.newBuilder().sslContext(AuthHttpIT.testTls).build();
  var cv=identity("cv");actor=Long.parseLong(cv[0]);cvToken=cv[1];svToken=identity("sv")[1];adminToken=identity("admin")[1];
 }
 @AfterAll void closeTransport(){if(transport!=null)transport.close();}
 @BeforeEach void resetClock()throws Exception{advance(NOW);}
 String login(String name)throws Exception{return send("POST","/api/xac-thuc/dang-nhap",Map.of("username",name,"password",PASSWORD),null,null).expect(200).json().path("accessToken").asText();}
 void advance(Instant at)throws Exception{TIME.set(at);cvToken=login(cvName);svToken=login(svName);adminToken=login(adminName);}
 @Test void dashboardIsGlobalPagedAndProtected()throws Exception{
  String path="/api/ctsv/mghp/minh-chung/nghia-vu?page=0&size=5";
  var body=send("GET",path,null,cvToken,null).expect(200).json();
  assertThat(body.path("items").isArray()).isTrue();assertThat(body.path("size").asInt()).isEqualTo(5);
  send("GET",path+"&state=paper_expired",null,cvToken,null).expect(200);
  send("GET",path,null,svToken,null).expect(403);
  send("GET",path,null,adminToken,null).expect(403);
  send("GET",path,null,null,null).expect(401);
 }
 @Test void auditIdentifiesAnActorEvenWhenTheProfileHasNoDisplayName()throws Exception{
  var work=work();String name=jdbc.queryForObject("SELECT ho_ten FROM dbo.nguoi_dung WHERE id=?",String.class,actor);
  try{jdbc.update("UPDATE dbo.nguoi_dung SET ho_ten=NULL WHERE id=?",actor);
   assertThat(get(work.request).json().path("history").get(0).path("actorName").asText()).isEqualTo(cvName+"@example.invalid");
  }finally{jdbc.update("UPDATE dbo.nguoi_dung SET ho_ten=? WHERE id=?",name,actor);}
 }
 record Published(long root,long submission,long policy,long term,long requirement,long file){}
 Published published()throws Exception{return published(false);}
 Published published(boolean hardCopy)throws Exception{return published(hardCopy,null);}
 Published published(boolean hardCopy,String rules)throws Exception{
  String mark="EL-"+UUID.randomUUID();
  // Each test gets its own student/token, avoiding accidental cross-root file ownership.
  var sv=identity("sv");svUser=Long.parseLong(sv[0]);svToken=sv[1];
  long student=jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE nguoi_dung_id=?",Long.class,svUser);
  long ethnic=id("INSERT dbo.dan_toc(ten) VALUES(N'SYNTHETIC EL')"),unit=id("INSERT dbo.don_vi(ma,ten) VALUES(?,N'SYNTHETIC EL')",mark);
  long cohort=id("INSERT dbo.khoa_hoc(ma) VALUES(?)",mark),cls=id("INSERT dbo.lop_sinh_hoat(ma,khoa_hoc_id,khoa_quan_ly_id) VALUES(?,?,?)",mark,cohort,unit);
  long term=id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc,nam_hoc_nguon) VALUES(?,N'SYNTHETIC EL HK2',?,'20270201','20270630',N'verified',N'SYNTHETIC',N'2026–2027')",mark,1000000+new Random().nextInt(1000000));
  long oldTerm=id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc,nam_hoc_nguon) VALUES(?,N'SYNTHETIC EL HK1',?,'20260901','20270131',N'verified',N'SYNTHETIC',N'2026–2027')",mark+"-HK1",3000000+new Random().nextInt(1000000));
  long process=id("INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,khoa_hoc_id,hoc_ky_bat_dau_id,ma_qua_trinh_hoc,trang_thai_doi_chieu,thoi_diem_bat_dau) VALUES(?,?,?,?,N'verified','20260901')",student,cohort,term,mark);
  long parent=jdbc.queryForObject("SELECT id FROM dbo.mghp_chinh_sach WHERE ma=N'M2'",Long.class);
  int rev=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=?",Integer.class,parent);
  long pv=id("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac) VALUES(?,?,N'SYNTHETIC EL',1,N'hoc_phi_chuong_trinh_chinh','20260101',N'draft',N'da_doi_chieu_nguon')",parent,rev);
  long group=id("INSERT dbo.mghp_nhom_yeu_cau_giay_to(phien_ban_chinh_sach_id,ma,ten,so_yeu_cau_toi_thieu_dat) VALUES(?,N'EL',N'SYNTHETIC EL',1)",pv);
  long req=id("INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,chu_the_minh_chung,can_doi_chieu_ban_giay) VALUES(?,N'EL-X',N'Giấy X',N'sinh_vien',?)",group,hardCopy);
  id("INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,chu_the_minh_chung,can_doi_chieu_ban_giay) VALUES(?,N'EL-Y',N'Giấy Y',N'sinh_vien',0)",group);
  if(rules!=null)jdbc.update("UPDATE dbo.mghp_giay_to_bat_buoc SET quy_tac_minh_chung=? WHERE nhom_id=?",rules,group);
  jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=? WHERE id=?",NOW.atOffset(ZoneOffset.UTC),pv);
  long round=id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'SYNTHETIC EL legacy',?,N'closed')",mark,oldTerm);
  jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,pv);
  long root=id("INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) VALUES(?,?,?,?,?,?,N'approved')",mark,round,student,process,parent,pv);
  long sub=id("""
   INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,
   ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
   VALUES(?,1,?,?,N'initial',?,?,NEWID(),N'SYNTHETIC EL',N'000000000000','20050820',N'Đà Nẵng',N'NAM',?,?,?,?,?,N'SYNTHETIC',N'0900000000')
   """,root,svUser,NOW.atOffset(ZoneOffset.UTC),round,pv,ethnic,cls,mark,cohort,unit);
  long eval=id("INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,so_phien_ban_danh_gia,ma_pham_vi,ho_so_nguon_id,phien_ban_ho_so_nguon_id,dot_xet_id,trang_thai_xu_ly,la_ban_hien_hanh,ket_qua) VALUES(?,?,?,?,1,N'hoc_phi_chuong_trinh_chinh',?,?,?,N'confirmed',1,N'dat')",student,process,oldTerm,pv,root,sub,round);
  long decision=id("INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd) VALUES(?,?)",round,mark);
  long version=id("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan) VALUES(?,1,N'draft',N'initial')",decision);
  long line=id("INSERT dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,danh_gia_dieu_kien_id,phien_ban_ho_so_nguon_id,ma_pham_vi) VALUES(?,?,?,?,?,?,?,N'hoc_phi_chuong_trinh_chinh')",version,student,process,oldTerm,pv,eval,sub);
  id("INSERT dbo.mghp_ket_qua_hoc_ky(ma_ket_qua_huong,lan_sua_doi,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,dong_qd_id,danh_gia_dieu_kien_id,la_ban_hien_hanh) VALUES(?,1,?,?,?,N'hoc_phi_chuong_trinh_chinh',?,?,1)",mark,student,process,oldTerm,line,eval);
  jdbc.update("UPDATE dbo.mghp_phien_ban_qd SET trang_thai=N'locked',thoi_diem_chot=? WHERE id=?",NOW.atOffset(ZoneOffset.UTC),version);
  id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,thoi_diem_cong_bo) VALUES(?,?,?)",version,mark,NOW.atOffset(ZoneOffset.UTC));
  long file=id("INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,nguoi_so_huu_id,kieu_phan_phoi,kich_thuoc_tep,sha256,pham_vi_hien_thi) VALUES(N'SYNTHETIC-EL-metadata.pdf',N'application/pdf',N'available',?,N'authenticated',100,REPLICATE('a',64),N'minh_chung')",svUser);
  jdbc.update("INSERT dbo.luot_tai_tep(id,nguoi_dung_id,ten_cloud,ma_cong_khai,loai_tep,kich_thuoc,sha256,trang_thai,tep_id,ma_tai_nguyen,doi_soat_sau) VALUES(NEWID(),?,N'synthetic-no-storage',?,N'evidence',100,REPLICATE('a',64),N'committed',?,?,?)",svUser,mark,file,mark,NOW.atOffset(ZoneOffset.UTC));
  return new Published(root,sub,pv,term,req,file);
 }
 Reply get(String path)throws Exception{return send("GET",path,null,cvToken,null).expect(200);}
 String context(Published p)throws Exception{
  var n=JSON.createObjectNode().put("semesterId",""+p.term).put("scopeCode","hoc_phi_chuong_trinh_chinh").put("policyVersionId",""+p.policy).putNull("roundId").put("reason","SYNTHETIC cập nhật kỳ sau");
  var reply=send("POST","/api/ctsv/mghp/ho-so/"+p.root+"/ngu-canh-minh-chung",n,cvToken,get("/api/ctsv/mghp/ho-so/"+p.root).tag()).expect(201);
  return "/api/ctsv/mghp/ngu-canh-minh-chung/"+reply.json().path("id").asText();
 }
 Reply duty(String path,Published p)throws Exception{return send("POST",path+"/nghia-vu",JSON.createObjectNode().put("requirementId",""+p.requirement).put("subjectKey","sinh_vien").put("reason","Cập nhật giấy X").putNull("neededBy"),cvToken,get(path).tag()).expect(201);}
 @Test void expiredNoResponseCanFinishWithoutFakeSubmissionAndOpenNextRound()throws Exception{
  var p=published();String ctx=context(p);var d=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Giấy X").put("deadline",NOW.plusSeconds(60).toString());issue.putArray("dutyIds").add(d);
  String request="/api/ctsv/mghp/minh-chung/yeu-cau/"+send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201).json().path("id").asText();
  TIME.set(NOW.plusSeconds(61));
  var body=send("POST",request+"/hoan-tat",Map.of("reason","Không phản hồi đúng hạn"),cvToken,get(request).tag()).expect(200).json();
  assertThat(body.path("outcome").asText()).isEqualTo("no_response");assertThat(body.path("status").asText()).isEqualTo("completed");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,p.root)).isEqualTo(1);
  issue.put("operationId",UUID.randomUUID().toString());issue.put("deadline",NOW.plusSeconds(120).toString());
  send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201);TIME.set(NOW);
 }
 @Test void oneImmutablePartialResponseDoesNotChangePublishedSource()throws Exception{
  var p=published();String oldHash=sourceHash(p);String ctx=context(p);var d=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Giấy X").put("deadline",NOW.plusSeconds(3600).toString());issue.putArray("dutyIds").add(d);
  String path="/api/ctsv/mghp/minh-chung/yeu-cau/"+send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201).json().path("id").asText();
  var before=get(path);var response=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",before.json().path("revisionId").asText());
  var item=response.putArray("items").addObject().put("itemId",before.json().path("items").get(0).path("id").asText()).put("mode","missing");
  for(var f:List.of("fileId","sourceDocumentId","documentNumber","issuer","issuedOn","expiresOn"))item.putNull(f);
  var accepted=send("POST",path+"/phan-hoi",response,svToken,before.tag()).expect(201);
  assertThat(accepted.json().path("items").get(0).path("receiptMode").asText()).isEqualTo("missing");
  send("POST",path+"/phan-hoi",response,svToken,before.tag()).expect(200);
  send("PUT",path+"/noi-dung",JSON.createObjectNode().put("reason","Thay đổi sai lịch sử").put("deadline",NOW.plusSeconds(3600).toString()).set("dutyIds",issue.path("dutyIds")),cvToken,get(path).tag()).expect(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,p.root)).isEqualTo(2);
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.mghp_ho_so WHERE id=?",String.class,p.root)).isEqualTo("approved");
  assertThat(sourceHash(p)).isEqualTo(oldHash);
 }
 String sourceHash(Published p){long round=jdbc.queryForObject("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,p.root);return new org.springframework.transaction.support.TransactionTemplate(manager).execute(s->reviewSources.read(round).sha256());}
 record Work(Published published,String context,String request){}
 Work work()throws Exception{return work(false);}
 Work work(boolean hardCopy)throws Exception{var p=published(hardCopy);String ctx=context(p);var body=duty(ctx,p).json();var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Cập nhật giấy X").put("deadline",NOW.plusSeconds(3600).toString());issue.putArray("dutyIds").add(body.path("duties").get(0).path("id").asText());
  var response=send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201);return new Work(p,ctx,"/api/ctsv/mghp/minh-chung/yeu-cau/"+response.json().path("id").asText());}
 Reply respond(Work work,String mode)throws Exception{var before=get(work.request);var body=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",before.json().path("revisionId").asText());
  var entry=body.putArray("items").addObject().put("itemId",before.json().path("items").get(0).path("id").asText()).put("mode",mode);
  for(var key:List.of("fileId","sourceDocumentId","documentNumber","issuer","issuedOn","expiresOn"))entry.putNull(key);
  if(mode.equals("provided"))entry.put("fileId",""+work.published.file);
  return send("POST",work.request+"/phan-hoi",body,svToken,before.tag()).expect(201);
 }
 @Test void finalVerificationAfterDeadlinePinsTheExactPaperAndDoesNotRepublish()throws Exception{
  var work=work();String oldHash=sourceHash(work.published);var supplied=respond(work,"provided").json();String item=supplied.path("items").get(0).path("id").asText();
  advance(NOW.plusSeconds(7200)); // New real JWT session after advancing time beyond token expiry.
  var checks=JSON.createArrayNode();for(var kind:List.of("form","content","validity","subject")){
   var checked=send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/kiem-tra",JSON.createObjectNode().put("kind",kind).put("result","pass").putNull("note"),cvToken,get(work.request).tag()).expect(201).json();
   checks.add(checked.path("items").get(0).path("checks").get(checked.path("items").get(0).path("checks").size()-1).path("id").asText());
  }
  var confirm=JSON.createObjectNode().put("result","satisfied").putNull("reason").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30").putNull("sourceConfirmationId");confirm.set("checkIds",checks);
  var verified=send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/xac-nhan",confirm,cvToken,get(work.request).tag()).expect(201).json();
  assertThat(verified.path("items").get(0).path("reviewResult").asText()).isEqualTo("satisfied");
  var finished=send("POST",work.request+"/hoan-tat",Map.of("reason","Đã xử lý xong"),cvToken,get(work.request).tag()).expect(200).json();
  assertThat(finished.path("outcome").asText()).isEqualTo("all_satisfied");assertThat(sourceHash(work.published)).isEqualTo(oldHash);
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_noi_dung_bo_sung SET cach_phan_hoi=N'missing' WHERE id=?",Long.parseLong(item))).isInstanceOf(org.springframework.dao.DataAccessException.class);
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_xac_nhan_minh_chung SET ly_do=N'edit history' WHERE muc_bo_sung_id=?",Long.parseLong(item))).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void deadlineExceptionIsExplicitAndRespondedContentCannotBeExtended()throws Exception{
  var work=work();var first=get(work.request);advance(NOW.plusSeconds(3601));
  var extend=JSON.createObjectNode().put("deadline",NOW.plusSeconds(7200).toString()).put("reason","Ngoại lệ có căn cứ").put("exceptional",false);
  send("PUT",work.request+"/han-nop",extend,cvToken,get(work.request).tag()).expect(409);
  extend.put("exceptional",true);var next=send("PUT",work.request+"/han-nop",extend,cvToken,get(work.request).tag()).expect(200).json();
  assertThat(next.path("revisions").size()).isEqualTo(2);assertThat(next.path("revisions").get(0).path("deadline").asText()).isEqualTo(NOW.plusSeconds(3600).toString());
  respond(work,"missing");send("PUT",work.request+"/han-nop",extend,cvToken,get(work.request).tag()).expect(409);
 }
 @Test void activeRequestRevisionAndOwnershipAreEnforced()throws Exception{
  var work=work();String previous=get(work.request).tag();var snapshot=get(work.request).json();
  var edit=JSON.createObjectNode().put("reason","Bổ sung hướng dẫn").put("deadline",NOW.plusSeconds(3600).toString());edit.putArray("dutyIds").add(snapshot.path("items").get(0).path("duty").path("id").asText());
  send("PUT",work.request+"/noi-dung",edit,cvToken,previous).expect(200);
  send("PUT",work.request+"/noi-dung",edit,cvToken,previous).expect(412);
  var duplicate=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Trùng yêu cầu").put("deadline",NOW.plusSeconds(3600).toString());duplicate.set("dutyIds",edit.path("dutyIds"));
  send("POST",work.context+"/yeu-cau",duplicate,cvToken,get(work.context).tag()).expect(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=? AND trang_thai IN('open','responded','expired')",Integer.class,work.published.root)).isEqualTo(1);
  var outsider=identity("sv")[1];send("GET",work.request,null,outsider,null).expect(404);
 }
 @Test void specialistCanReuseExistingCheckedPaperWithoutFakeStudentResponse()throws Exception{
  var p=published();long document=id("INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(?,?,?)",p.submission,p.requirement,svUser);
  jdbc.update("INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(?,?)",document,p.file);
  var checks=JSON.createArrayNode();for(var kind:List.of("form","content","validity","subject"))checks.add(""+id("INSERT dbo.mghp_ket_qua_kiem_tra_giay_to(giay_to_ho_so_id,loai_kiem_tra,ket_qua,thoi_diem_thao_tac) VALUES(?,?,N'pass',?)",document,kind,NOW.atOffset(ZoneOffset.UTC)));
  String hash=sourceHash(p);String ctx=context(p);var duty=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  var input=JSON.createObjectNode().put("documentId",""+document).put("reason","Đã đối chiếu căn cứ và metadata cho kỳ này").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30");input.set("checkIds",checks);
  send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+duty+"/xac-nhan-giay-cu",input,cvToken,get(ctx).tag()).expect(201);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=?",Integer.class,p.root)).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,p.root)).isEqualTo(1);
  assertThat(sourceHash(p)).isEqualTo(hash);
 }
 @Test void contextSourceIsSealedForItsExactRoundAndP10ReadsItsSnapshot()throws Exception{
  var p=published();String ctx=context(p);var d=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  long doc=id("INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(?,?,?)",p.submission,p.requirement,svUser);
  jdbc.update("INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(?,?)",doc,p.file);var checks=JSON.createArrayNode();
  for(var kind:List.of("form","content","validity","subject"))checks.add(""+id("INSERT dbo.mghp_ket_qua_kiem_tra_giay_to(giay_to_ho_so_id,loai_kiem_tra,ket_qua) VALUES(?,?,N'pass')",doc,kind));
  var verify=JSON.createObjectNode().put("documentId",""+doc).put("reason","Đủ căn cứ hiện hành").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30");verify.set("checkIds",checks);
  var verified=send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+d+"/xac-nhan-giay-cu",verify,cvToken,get(ctx).tag()).expect(201).json();
  String proof=verified.path("confirmationId").asText();
  // A new term is selected explicitly, not by moving the historical root to another round.
  long round=id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai,thoi_diem_chot_online,sha256_nguon_chot_online,nguoi_chot_online_id) VALUES(?,N'SYNTHETIC EL source',?,N'closed',?,REPLICATE('b',64),?)","EL-SOURCE-"+UUID.randomUUID(),p.term,NOW.atOffset(ZoneOffset.UTC),actor);
  jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,p.policy);
  send("PUT",ctx+"/dot-xet",Map.of("roundId",""+round,"reason","Chọn nguồn xét chính xác"),cvToken,get(ctx).tag()).expect(200);
  var eval=JSON.createObjectNode().put("applicationId",""+p.root).put("submissionId",""+p.submission).putNull("benefitId").putNull("updateSubmissionId")
   .put("processId",""+jdbc.queryForObject("SELECT qua_trinh_hoc_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,p.root)).put("semesterId",""+p.term).put("policyVersionId",""+p.policy)
   .put("scopeCode","hoc_phi_chuong_trinh_chinh").put("result","dat").putNull("reason").put("timeEvidence","Đối chiếu kỳ mới").putNull("ageReferenceDate").putNull("birthDateUsed").putNull("statusHistoryId").put("evidenceContextId",ctx.substring(ctx.lastIndexOf('/')+1));
  eval.putArray("criteria");eval.putArray("evidence").addObject().put("documentId",""+doc).putNull("criterionId").put("from","2027-02-01").put("to","2027-06-30").put("result","dat").putNull("reason").put("confirmationId",proof);
  eval.putArray("eligiblePeriods").addObject().put("from","2027-02-01").put("to","2027-06-30").put("evidence","SYNTHETIC đã xác minh");
  var draft=send("POST","/api/ctsv/mghp/danh-gia",eval,cvToken,null).expect(201);String path="/api/ctsv/mghp/danh-gia/"+draft.json().path("id").asText();
  jdbc.update("UPDATE dbo.qua_trinh_theo_hoc SET ngay_ket_thuc_thuc_te='20270331' WHERE id=(SELECT qua_trinh_hoc_id FROM dbo.mghp_ho_so WHERE id=?)",p.root);
  send("POST",path+"/xac-nhan",JSON.createObjectNode().putNull("reason"),cvToken,get(path).tag()).expect(409);
  jdbc.update("UPDATE dbo.qua_trinh_theo_hoc SET ngay_ket_thuc_thuc_te=NULL WHERE id=(SELECT qua_trinh_hoc_id FROM dbo.mghp_ho_so WHERE id=?)",p.root);
  send("POST",path+"/xac-nhan",JSON.createObjectNode().putNull("reason"),cvToken,get(path).tag()).expect(200);
  String closure="/api/ctsv/mghp/dot-xet/"+round+"/dong-xet";var preflight=get(closure+"?semesterId="+p.term);
  assertThat(preflight.json().path("eligibleCount").asInt()).isEqualTo(1);
  // A pending duty on another round must not block this exact source set.
  var other=published();String otherContext=context(other);duty(otherContext,other);
  assertThat(get(closure+"?semesterId="+p.term).json().path("blockers").size()).isZero();
  String fault="tr_el_seal_"+UUID.randomUUID().toString().replace("-","");
  try{
   jdbc.execute("CREATE TRIGGER dbo.["+fault+"] ON dbo.mghp_nguon_chot_dot AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE dot_xet_id="+round+") THROW 51191,N'SYNTHETIC seal rollback',1; END");
   send("POST",closure,Map.of("semesterId",""+p.term,"reason","Chốt đúng nguồn"),cvToken,preflight.tag()).expect(500);
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_nguon_chot_dot WHERE dot_xet_id=?",Integer.class,round)).isZero();
   assertThat(jdbc.queryForObject("SELECT giao_thuc_nguon FROM dbo.mghp_dot_xet WHERE id=?",Integer.class,round)).isNull();
   assertThat(jdbc.queryForObject("SELECT thoi_diem_dong_xet FROM dbo.mghp_dot_xet WHERE id=?",Object.class,round)).isNull();
  }finally{jdbc.execute("DROP TRIGGER IF EXISTS dbo.["+fault+"]");}
  var closed=send("POST",closure,Map.of("semesterId",""+p.term,"reason","Chốt đúng nguồn"),cvToken,preflight.tag()).expect(200);
  assertThat(jdbc.queryForObject("SELECT giao_thuc_nguon FROM dbo.mghp_dot_xet WHERE id=?",Integer.class,round)).isEqualTo(2);
  assertThat(get(closure+"?semesterId="+p.term).json().path("sourceSha256").asText()).isEqualTo(closed.json().path("sourceSha256").asText());
  var decision=JSON.createObjectNode().put("roundId",""+round).put("code","EL-DECISION-"+UUID.randomUUID()).put("type","initial").putNull("number").putNull("date").putNull("issuingUnitId");
  send("POST","/api/ctsv/mghp/quyet-dinh",decision,cvToken,null).expect(201);
  send("PUT",path,eval,cvToken,get(path).tag()).expect(409);
 }
 @Test void twoConcurrentIssueCommandsCreateOnlyOneActiveRequest()throws Exception{
  var p=published();String ctx=context(p);String d=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  var one=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","SYNTHETIC race").put("deadline",NOW.plusSeconds(3600).toString());one.putArray("dutyIds").add(d);var two=one.deepCopy().put("operationId",UUID.randomUUID().toString());String tag=get(ctx).tag();
  try(var threads=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
   var a=threads.submit(()->send("POST",ctx+"/yeu-cau",one,cvToken,tag));var b=threads.submit(()->send("POST",ctx+"/yeu-cau",two,cvToken,tag));
   assertThat(java.util.stream.Stream.of(a.get().status,b.get().status).sorted().toList()).isEqualTo(List.of(201,412));
  }
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=? AND trang_thai IN(N'open',N'responded',N'expired')",Integer.class,p.root)).isEqualTo(1);
 }
 @Test void concurrentOfficialResponseReplaysOneSnapshotInsteadOfSubmittingTwice()throws Exception{
  var work=work();var before=get(work.request);var n=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",before.json().path("revisionId").asText());
  var x=n.putArray("items").addObject().put("itemId",before.json().path("items").get(0).path("id").asText()).put("mode","missing");for(var f:List.of("fileId","sourceDocumentId","documentNumber","issuer","issuedOn","expiresOn"))x.putNull(f);
  try(var threads=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
   var a=threads.submit(()->send("POST",work.request+"/phan-hoi",n,svToken,before.tag()));var b=threads.submit(()->send("POST",work.request+"/phan-hoi",n,svToken,before.tag()));
   assertThat(java.util.stream.Stream.of(a.get().status,b.get().status).sorted().toList()).isEqualTo(List.of(200,201));
  }
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,work.published.root)).isEqualTo(2);
 }
 @Test void notificationFailureRollsBackRequestContentAuditAndDutyTransition()throws Exception{
  var p=published();String ctx=context(p);String d=duty(ctx,p).json().path("duties").get(0).path("id").asText();String code=jdbc.queryForObject("SELECT ma_ho_so FROM dbo.mghp_ho_so WHERE id=?",String.class,p.root);
  assertThat(code).matches("EL-[0-9a-f-]{36}");String trigger="tr_el_test_notice_"+UUID.randomUUID().toString().replace("-","");
  var n=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","SYNTHETIC atomic failure").put("deadline",NOW.plusSeconds(3600).toString());n.putArray("dutyIds").add(d);String tag=get(ctx).tag();
  try{
   jdbc.execute("CREATE TRIGGER dbo.["+trigger+"] ON dbo.thong_bao AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE noi_dung LIKE N'%"+code+"%') THROW 51190,N'SYNTHETIC EL notification fault',1; END");
   send("POST",ctx+"/yeu-cau",n,cvToken,tag).expect(500);
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=?",Integer.class,p.root)).isZero();
   assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.mghp_nghia_vu_minh_chung WHERE id=?",String.class,Long.parseLong(d))).isEqualTo("needed");
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_nhat_ky_ho_so WHERE ho_so_id=? AND hanh_dong=N'EL_REQUEST_REVISION'",Integer.class,p.root)).isZero();
  }finally{jdbc.execute("DROP TRIGGER IF EXISTS dbo.["+trigger+"]");}
  send("POST",ctx+"/yeu-cau",n,cvToken,tag).expect(201);
 }
 @Test void addingPaperKeepsIssuedRevisionAndRequiresStudentToReadTheNewContent()throws Exception{
  var work=work();var old=get(work.request);var original=old.json();
  long next=jdbc.queryForObject("SELECT y.id FROM dbo.mghp_giay_to_bat_buoc x JOIN dbo.mghp_giay_to_bat_buoc y ON y.nhom_id=x.nhom_id AND y.ma=N'EL-Y' WHERE x.id=?",Long.class,work.published.requirement);
  var added=send("POST",work.context+"/nghia-vu",JSON.createObjectNode().put("requirementId",""+next).put("subjectKey","sinh_vien").put("reason","Cần thêm giấy Y").putNull("neededBy"),cvToken,get(work.context).tag()).expect(201).json();
  var edit=JSON.createObjectNode().put("reason","Giấy X và Y").put("deadline",original.path("deadline").asText());var ids=edit.putArray("dutyIds");added.path("duties").forEach(d->ids.add(d.path("id").asText()));
  var changed=send("PUT",work.request+"/noi-dung",edit,cvToken,get(work.request).tag()).expect(200).json();
  assertThat(changed.path("items").size()).isEqualTo(2);assertThat(changed.path("revisions").get(0).path("items").size()).isEqualTo(1);
  assertThat(changed.path("deadline")).isEqualTo(original.path("deadline"));
  var reply=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",original.path("revisionId").asText());reply.putArray("items");
  send("POST",work.request+"/phan-hoi",reply,svToken,old.tag()).expect(412);
  var dashboard=get("/api/ctsv/mghp/minh-chung/nghia-vu?semesterId="+work.published.term+"&state=needed").json();
  assertThat(dashboard.path("totalElements").asInt()).isZero();
  assertThat(dashboard.path("counts").findValuesAsText("status")).contains("waiting");
  assertThat(get("/api/ctsv/mghp/minh-chung/tuy-chon").json().path("policies").size()).isPositive();
 }
 @Test void finalVerificationCannotSkipMandatoryHardCopyOrEditFinalObservations()throws Exception{
  var work=work(true);var supplied=respond(work,"provided").json();String item=supplied.path("items").get(0).path("id").asText();var checks=JSON.createArrayNode();
  for(String kind:List.of("form","content","validity","subject")){
   var after=send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/kiem-tra",Map.of("kind",kind,"result","pass","note","SYNTHETIC"),cvToken,get(work.request).tag()).expect(201).json();
   checks.add(after.path("items").get(0).path("checks").get(after.path("items").get(0).path("checks").size()-1).path("id").asText());
  }
  var input=JSON.createObjectNode().put("result","satisfied").putNull("reason").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30").putNull("sourceConfirmationId");input.set("checkIds",checks);
  send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/xac-nhan",input,cvToken,get(work.request).tag()).expect(409);
  var checked=send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/kiem-tra",Map.of("kind","hard_copy","result","pass","note","Đã kiểm bản cứng"),cvToken,get(work.request).tag()).expect(201).json();
  checks.add(checked.path("items").get(0).path("checks").get(4).path("id").asText());
  send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/xac-nhan",input,cvToken,get(work.request).tag()).expect(201);
  // Finalized observations cannot be modified through the workflow either.
  send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/kiem-tra",Map.of("kind","content","result","fail","note","Không sửa xác nhận cũ"),cvToken,get(work.request).tag()).expect(409);
 }
 @Test void supersededEpisodeCannotBeReopenedAndEmptyContextRemainsDiscoverable()throws Exception{
  var work=work();respond(work,"missing");var first=get(work.request);String item=first.json().path("items").get(0).path("id").asText();
  var reject=JSON.createObjectNode().put("result","unsatisfied").put("reason","Chưa cung cấp giấy").put("expiryKind","unknown").putNull("issuedOn").putNull("expiresOn").putNull("proofFrom").putNull("proofUntil").putNull("sourceConfirmationId");reject.putArray("checkIds");
  send("POST","/api/ctsv/mghp/minh-chung/muc/"+item+"/xac-nhan",reject,cvToken,get(work.request).tag()).expect(201);
  send("POST",work.request+"/hoan-tat",Map.of("reason","Đã xử lý vòng đầu"),cvToken,get(work.request).tag()).expect(200);
  String next=context(work.published);long y=jdbc.queryForObject("SELECT y.id FROM dbo.mghp_giay_to_bat_buoc x JOIN dbo.mghp_giay_to_bat_buoc y ON y.nhom_id=x.nhom_id AND y.ma=N'EL-Y' WHERE x.id=?",Long.class,work.published.requirement);
  send("POST",work.context+"/nghia-vu",JSON.createObjectNode().put("requirementId",""+y).put("subjectKey","sinh_vien").put("reason","Không mở lại vòng cũ").putNull("neededBy"),cvToken,get(work.context).tag()).expect(409);
  var options=get("/api/ctsv/mghp/minh-chung/tuy-chon?applicationId="+work.published.root).json();
  assertThat(options.path("applications").get(0).path("contexts").findValuesAsText("id")).contains(next.substring(next.lastIndexOf('/')+1));
 }
 @Test void manualOnlyScanDoesNotCreateInvisibleEmptyContext()throws Exception{
  var p=published(false,"{\"allowManual\":true}");
  send("POST","/api/ctsv/mghp/minh-chung/ra-soat",Map.of("semesterId",""+p.term,"afterRootId",""+(p.root-1),"size",1),cvToken,null).expect(200);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=?",Integer.class,p.root)).isZero();
 }
 @Test void carriedPaperCannotSatisfyANewPeriodicSubmission()throws Exception{
  var p=published(false,"{\"eachSemester\":true}");String ctx=context(p);
  long y=jdbc.queryForObject("SELECT y.id FROM dbo.mghp_giay_to_bat_buoc x JOIN dbo.mghp_giay_to_bat_buoc y ON y.nhom_id=x.nhom_id AND y.ma=N'EL-Y' WHERE x.id=?",Long.class,p.requirement);
  long oldDoc=id("INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(?,?,?)",p.submission,y,svUser);
  jdbc.update("INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(?,?)",oldDoc,p.file);
  jdbc.update("INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) SELECT ?,hoc_ky_ap_dung_id,? FROM dbo.mghp_danh_gia_dieu_kien WHERE ho_so_nguon_id=?",p.submission,p.policy,p.root);
  String x=duty(ctx,p).json().path("duties").get(0).path("id").asText();var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Chỉ cập nhật X").put("deadline",NOW.plusSeconds(3600).toString());issue.putArray("dutyIds").add(x);
  String req="/api/ctsv/mghp/minh-chung/yeu-cau/"+send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201).json().path("id").asText();
  var current=new Work(p,ctx,req);respond(current,"provided");
  long carried=jdbc.queryForObject("SELECT id FROM dbo.mghp_giay_to_ho_so WHERE giay_nguon_id=?",Long.class,oldDoc);
  // Stop the first request without inventing verification for the carried Y.
  send("POST",req+"/huy",Map.of("reason","SYNTHETIC kết thúc để kiểm vòng tiếp"),cvToken,get(req).tag()).expect(200);
  var added=send("POST",ctx+"/nghia-vu",JSON.createObjectNode().put("requirementId",""+y).put("subjectKey","sinh_vien").put("reason","Kỳ này cần giấy Y mới").putNull("neededBy"),cvToken,get(ctx).tag()).expect(201).json();
  String duty=added.path("duties").get(1).path("id").asText();var checks=JSON.createArrayNode();for(String kind:List.of("form","content","validity","subject"))checks.add(""+id("INSERT dbo.mghp_ket_qua_kiem_tra_giay_to(giay_to_ho_so_id,loai_kiem_tra,ket_qua) VALUES(?,?,N'pass')",carried,kind));
  var adopt=JSON.createObjectNode().put("documentId",""+carried).putNull("reason").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30");adopt.set("checkIds",checks);
  assertThat(send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+duty+"/xac-nhan-giay-cu",adopt,cvToken,get(ctx).tag()).expect(409).json().path("code").asText()).isEqualTo("EVIDENCE_PERIOD_NOT_COVERED");
  issue.put("operationId",UUID.randomUUID().toString());issue.set("dutyIds",JSON.createArrayNode().add(duty));
  req="/api/ctsv/mghp/minh-chung/yeu-cau/"+send("POST",ctx+"/yeu-cau",issue,cvToken,get(ctx).tag()).expect(201).json().path("id").asText();var before=get(req);
  var input=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",before.json().path("revisionId").asText());var row=input.putArray("items").addObject().put("itemId",before.json().path("items").get(0).path("id").asText()).put("mode","reused").put("sourceDocumentId",""+carried);for(String key:List.of("fileId","documentNumber","issuer","issuedOn","expiresOn"))row.putNull(key);
  send("POST",req+"/phan-hoi",input,svToken,before.tag()).expect(409);
 }

 @Test void verifiedLegacyReceivedHardCopyCanBeReusedForAnEligibleLaterTerm()throws Exception{
  var p=published(true);String ctx=context(p);String d=duty(ctx,p).json().path("duties").get(0).path("id").asText();
  long doc=id("INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(?,?,?)",p.submission,p.requirement,svUser);jdbc.update("INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(?,?)",doc,p.file);var checks=JSON.createArrayNode();
  for(String kind:List.of("form","content","validity","subject","hard_copy"))checks.add(""+id("INSERT dbo.mghp_ket_qua_kiem_tra_giay_to(giay_to_ho_so_id,loai_kiem_tra,ket_qua) VALUES(?,?,?)",doc,kind,kind.equals("hard_copy")?"received":"pass"));
  var n=JSON.createObjectNode().put("documentId",""+doc).putNull("reason").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-12-31");n.set("checkIds",checks);
  String proof=send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+d+"/xac-nhan-giay-cu",n,cvToken,get(ctx).tag()).expect(201).json().path("confirmationId").asText();
  long term=id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,nam_hoc_nguon) VALUES(?,N'SYNTHETIC học kỳ tiếp',NULL,'20270701','20271231',N'verified',N'2027-2028')","EL-TERM-"+UUID.randomUUID());
  n=JSON.createObjectNode().put("semesterId",""+term).put("scopeCode","hoc_phi_chuong_trinh_chinh").put("policyVersionId",""+p.policy).putNull("roundId").put("reason","Rà soát kỳ tiếp theo");
  String next="/api/ctsv/mghp/ngu-canh-minh-chung/"+send("POST","/api/ctsv/mghp/ho-so/"+p.root+"/ngu-canh-minh-chung",n,cvToken,get("/api/ctsv/mghp/ho-so/"+p.root).tag()).expect(201).json().path("id").asText();String later=duty(next,p).json().path("duties").get(0).path("id").asText();
  send("PUT","/api/ctsv/mghp/minh-chung/nghia-vu/"+later+"/tai-su-dung",Map.of("confirmationId",proof,"reason","Đã kiểm khoảng và quy tắc kỳ tiếp"),cvToken,get(next).tag()).expect(200);
 }

}
