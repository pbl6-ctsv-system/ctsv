package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import pbl6.ctsv.mghp.application.DeferredReviewDatabase;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import static org.assertj.core.api.Assertions.*;


/** Real HTTPS, JWT/AUTH11, JPA and guarded SQL Server. No API/storage/provider response stubs. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 classes={DeferredReviewHttpIT.Config.class},
 properties={"ctsv.auth.enabled=true","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true",
 "ctsv.mghp.applications.enabled=true","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="dr.test.enabled",matches="true")
class DeferredReviewHttpIT {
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
  @Bean DataSource timelineSource() throws Exception {return DeferredReviewDatabase.migrate();}
  @Bean @Primary Clock timelineClock(){return new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}public Instant instant(){return TIME.get();}};}
 }
 @DynamicPropertySource static void configuration(DynamicPropertyRegistry r)throws Exception {AuthHttpIT.configuration(r);}
 @LocalServerPort int port;
 @Autowired JdbcTemplate jdbc;
 @Autowired pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess reviewSources;
 @Autowired org.springframework.transaction.PlatformTransactionManager manager;
 String cvToken,svToken,adminToken;long actor,semester,policy,svUser,adminUser,requirement,criterion;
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
  var cv=identity("cv");actor=Long.parseLong(cv[0]);cvToken=cv[1];var sv=identity("sv");svUser=Long.parseLong(sv[0]);svToken=sv[1];var admin=identity("admin");adminUser=Long.parseLong(admin[0]);adminToken=admin[1];
  semester=id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'Học kỳ thử nghiệm lịch MGHP',?,?,?,N'verified',N'SYNTHETIC timeline calendar')","TL-"+UUID.randomUUID(),10000+new Random().nextInt(1000000),java.sql.Date.valueOf("2026-09-01"),java.sql.Date.valueOf("2027-01-31"));
  long parent=jdbc.queryForObject("SELECT id FROM dbo.mghp_chinh_sach WHERE ma=N'M2'",Long.class);
  int revision=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=?",Integer.class,parent);
  policy=id("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac) VALUES(?,?,N'SYNTHETIC chính sách kiểm thử lịch',0.5,N'hoc_phi_chuong_trinh_chinh','2026-01-01',N'draft',N'da_doi_chieu_nguon')",parent,revision);
  long group=id("INSERT dbo.mghp_nhom_yeu_cau_giay_to(phien_ban_chinh_sach_id,ma,ten,so_yeu_cau_toi_thieu_dat) VALUES(?,N'TL',N'Giấy thử nghiệm',1)",policy);
  requirement=id("INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,loai_giay_to,chu_the_minh_chung) VALUES(?,N'TL',N'Giấy thử nghiệm',N'xac_nhan_khuyet_tat',N'sinh_vien')",group);
  jdbc.update("INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,loai_giay_to,chu_the_minh_chung) VALUES(?,N'OR-B',N'Giấy thay thế không bắt buộc nộp cùng A',N'xac_nhan_khac',N'sinh_vien')",group);
  criterion=id("INSERT dbo.mghp_tieu_chi_chinh_sach(phien_ban_chinh_sach_id,ma,ten,bat_buoc,co_dieu_kien_ap_dung) VALUES(?,N'TL',N'Đối chiếu căn cứ',1,0)",policy);
  jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=? WHERE id=?",NOW.atOffset(ZoneOffset.UTC),policy);
  int business=jdbc.queryForObject("SELECT COALESCE(MAX(business_number),0)+1 FROM dbo.mghp_policy_version_config WHERE policy_id=?",Integer.class,parent);
  long configuration=id("INSERT dbo.mghp_policy_version_config(policy_id,business_number,current_physical_id,content_revision,active) VALUES(?,?,?,1,1)",parent,business,policy);
  jdbc.update("INSERT dbo.mghp_policy_content_revision(physical_id,configuration_id,content_revision,code_snapshot,rule_code_snapshot) VALUES(?,?,1,N'M2',N'M2')",policy,configuration);

 }
 @BeforeEach void restoreTime(){TIME.set(NOW);semester=id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'SYNTHETIC DR',NULL,'20260901','20270131',N'verified',N'SYNTHETIC DR')","DR-"+UUID.randomUUID());}
 @AfterAll void closeTransport(){if(transport!=null)transport.close();}
 ObjectNode plan(){var n=JSON.createObjectNode();for(var f:List.of("supplementPlannedStartAt","supplementPlannedEndAt","reviewPlannedStartAt","councilPlannedDate","signingPlannedStartAt","signingPlannedEndAt","publicationPlannedStartAt","publicationPlannedEndAt"))n.putNull(f);return n;}
 ObjectNode content(){var n=JSON.createObjectNode();n.put("code","TL-"+UUID.randomUUID());n.put("semesterId",""+semester);n.put("name","Đợt hỗ trợ học phí học kỳ I — thử nghiệm");n.putNull("description");n.put("opensAt",NOW.minusSeconds(86400).toString());n.put("submissionDeadline",NOW.plusSeconds(10).toString());n.put("reviewDeadline",NOW.plusSeconds(172800).toString());n.put("allowRetroactive",true);n.put("retroactiveMode","theo_phap_luat");n.put("midSemesterMode","khoang_ngay_chuyen_vien_xac_nhan");n.putArray("policyVersions").addObject().put("policyVersionId",""+policy).putNull("applicationTemplateFileId").put("order",1);return n;}
 String create()throws Exception{
  // Independent synthetic round precondition; round-sequencing APIs have their own regression suite.
  long round=id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai,thoi_diem_mo,han_nop,han_ra_soat,cho_phep_truy_linh,che_do_truy_linh,cach_xet_thay_doi_giua_ky) VALUES(?,N'SYNTHETIC DR',?,N'draft',?,?,?,1,N'theo_phap_luat',N'khoang_ngay_chuyen_vien_xac_nhan')","DR-"+UUID.randomUUID(),semester,NOW.minusSeconds(86400).atOffset(ZoneOffset.UTC),NOW.plusSeconds(86400).atOffset(ZoneOffset.UTC),NOW.plusSeconds(172800).atOffset(ZoneOffset.UTC));
  jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,policy);return BASE+"/"+round;
 }
 void openFixture(String round){jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'open' WHERE id=?",Long.parseLong(round.substring(round.lastIndexOf('/')+1)));}
 Reply read(String path)throws Exception{return send("GET",path,null,cvToken,null).expect(200);}
 Reply action(String path,String suffix)throws Exception{return send("POST",path+suffix,Map.of("reason","Kiểm tra lịch SYNTHETIC"),cvToken,read(path).tag());}
 record Source(long root,long sub,long process,long doc,ObjectNode evaluation) {}
 Source source(String path)throws Exception{return source(path,null);}
 Source source(String path,Long existingProcess)throws Exception{
  long round=Long.parseLong(path.substring(path.lastIndexOf('/')+1));String code="TL-"+UUID.randomUUID();
  long sv=jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE nguoi_dung_id=?",Long.class,svUser);
  long ethnic=id("INSERT dbo.dan_toc(ten) VALUES(N'Dân tộc thử nghiệm')"),unit=id("INSERT dbo.don_vi(ma,ten) VALUES(?,N'Khoa thử nghiệm')",code);
  long cohort=id("INSERT dbo.khoa_hoc(ma) VALUES(?)",code),cls=id("INSERT dbo.lop_sinh_hoat(ma,khoa_hoc_id,khoa_quan_ly_id) VALUES(?,?,?)",code,cohort,unit);
  long process=existingProcess==null?id("INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,khoa_hoc_id,hoc_ky_bat_dau_id,ma_qua_trinh_hoc,trang_thai_doi_chieu,thoi_diem_bat_dau) VALUES(?,?,?,?,N'verified','20260901')",sv,cohort,semester,code):existingProcess;
  long parent=jdbc.queryForObject("SELECT chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Long.class,policy);
  long root=id("INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) VALUES(?,?,?,?,?,?,N'submitted')",code,round,sv,process,parent,policy);
  long sub=id("""
   INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,
    ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,
    khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
   VALUES(?,1,?,?,N'initial',?,?,NEWID(),N'Sinh viên kiểm thử',N'000000000000','20050820',N'Đà Nẵng',N'NAM',?,?,N'TL',?,?,N'Địa chỉ giả lập',N'0900000000')
   """,root,svUser,NOW.atOffset(ZoneOffset.UTC),round,policy,ethnic,cls,cohort,unit);
  jdbc.update("INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) VALUES(?,?,?)",sub,semester,policy);
  long file=id("INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,nguoi_so_huu_id,kieu_phan_phoi,kich_thuoc_tep,sha256,pham_vi_hien_thi) VALUES(N'SYNTHETIC-metadata-only.pdf',N'application/pdf',N'available',?,N'authenticated',100,REPLICATE('a',64),N'minh_chung')",svUser);
  // SQL-only metadata fixture for concurrency. No claim of real PDF upload or Cloudinary delivery.
  jdbc.update("INSERT dbo.luot_tai_tep(id,nguoi_dung_id,ten_cloud,ma_cong_khai,loai_tep,kich_thuoc,sha256,trang_thai,tep_id,ma_tai_nguyen,doi_soat_sau) VALUES(NEWID(),?,N'synthetic-no-storage',?,N'evidence',100,REPLICATE('a',64),N'committed',?,?,?)",svUser,"synthetic-timeline-"+file,file,"synthetic-"+file,NOW.atOffset(ZoneOffset.UTC));
  long doc=id("INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(?,?,?)",sub,requirement,svUser);
  jdbc.update("INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(?,?)",doc,file);
  var e=JSON.createObjectNode().put("applicationId",""+root).put("submissionId",""+sub).putNull("benefitId").putNull("updateSubmissionId")
   .put("processId",""+process).put("semesterId",""+semester).put("policyVersionId",""+policy).put("scopeCode","hoc_phi_chuong_trinh_chinh")
   .put("result","can_xac_minh").put("reason","Cần kiểm tra thêm căn cứ synthetic").putNull("timeEvidence").putNull("ageReferenceDate").putNull("birthDateUsed").putNull("statusHistoryId");
  e.putArray("criteria").addObject().put("criterionId",""+criterion).put("result","can_xac_minh").putNull("reasonCode").put("note","Chờ xác minh");
  e.putArray("evidence").addObject().put("documentId",""+doc).putNull("criterionId").putNull("from").putNull("to").put("result","can_xac_minh").put("reason","Chờ xác minh");
  e.putArray("eligiblePeriods");return new Source(root,sub,process,doc,e);
 }


 record Prepared(String round,Source source,Reply draft){}
 Prepared prepared()throws Exception{return prepared(1,null);}
 Prepared prepared(int count,Long process)throws Exception{
  String round=create();openFixture(round);Source f=null;
  for(int i=0;i<count;i++){f=source(round,process);assess(f,"2026-10-31");}
  closeReview(round);return new Prepared(round,f,null);
 }
 void assess(Source f,String until)throws Exception{
  for(var kind:List.<String>of())send("POST","/api/ctsv/mghp/giay-to-da-nop/"+f.doc+"/kiem-tra",Map.of("kind",kind,"result","pass","note","Đã đối chiếu fixture P10","replacesCheckId",JSON.nullNode()),cvToken,read("/api/ctsv/mghp/ho-so/"+f.root).tag()).expect(201);

  send("POST","/api/ctsv/mghp/giay-to-da-nop/"+f.doc+"/xac-nhan-ban-cung",JSON.createObjectNode().put("received",true).putNull("note"),cvToken,read("/api/ctsv/mghp/ho-so/"+f.root).tag()).expect(201);
  var body=f.evaluation.deepCopy();body.put("result","dat").put("reason","Đủ căn cứ synthetic P10").put("timeEvidence","Chỉ hưởng trong khoảng nguồn");
  body.putArray("criteria");body.putNull("reason");
  ((ObjectNode)body.path("evidence").get(0)).put("result","dat").put("from","2026-09-01").put("to",until);
  body.withArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to",until).put("evidence","Đúng khoảng căn cứ, không lấp phần kỳ");
  var e=send("POST","/api/ctsv/mghp/danh-gia",body,cvToken,null).expect(201);
  send("POST","/api/ctsv/mghp/danh-gia/"+e.json().path("id").asText()+"/xac-nhan",Map.of("reason","Đã kiểm chứng P10"),cvToken,e.tag()).expect(200);
 }
 void closeReview(String round)throws Exception{
  if("open".equals(read(round).json().path("status").asText()))action(round,"/dong-nhan-ho-so").expect(200);
  send("POST",round+"/dong-xet",Map.of("semesterId",""+semester,"reason","Đủ căn cứ cho Hội đồng P10"),cvToken,read(round+"/dong-xet?semesterId="+semester).tag()).expect(200);
 }
 ObjectNode decision(String round){return JSON.createObjectNode().put("roundId",round.substring(round.lastIndexOf('/')+1)).put("code","P10-"+UUID.randomUUID()).put("type","initial").putNull("number").putNull("date").putNull("issuingUnitId");}
 ObjectNode meeting(){return JSON.createObjectNode().put("minutesCode","P10-BB-"+UUID.randomUUID()).putNull("reference").put("meetingAt",NOW.minusSeconds(60).toString()).put("place","Phòng họp thử nghiệm").put("reason","Hội đồng đồng ý toàn bộ nguồn hợp lệ");}
 String vp(Reply r)throws Exception{return "/api/ctsv/mghp/phien-ban-quyet-dinh/"+r.json().path("id").asText();}
 Reply draft(Prepared p)throws Exception{return send("POST","/api/ctsv/mghp/quyet-dinh",decision(p.round),cvToken,null).expect(201);}


 void approveOnline(Source f)throws Exception{
  String app="/api/ctsv/mghp/ho-so/"+f.root;
  for(var kind:List.of("form","content","validity","subject"))send("POST","/api/ctsv/mghp/giay-to-da-nop/"+f.doc+"/kiem-tra",JSON.createObjectNode().put("kind",kind).put("result","pass").putNull("note").putNull("replacesCheckId"),cvToken,read(app).tag()).expect(201);
  send("PUT",app+"/dieu-kien-online",Map.of("submissionId",""+f.sub,"policyVersionId",""+policy,"definitionVersion","mghp-online-20261128-v1","checkedKeys",List.of("M2.1","M2.2")),cvToken,read(app).tag()).expect(200);
  send("POST",app+"/ket-luan",Map.of("result","approved"),cvToken,read(app).tag()).expect(200);
 }
 void sealOnline(String round)throws Exception{
  String path=round+"/chot-ho-so-online";send("POST",path,Map.of("semesterId",""+semester,"reason","Đã duyệt online toàn bộ fixture DR"),cvToken,read(path+"?semesterId="+semester).tag()).expect(200);
 }
 @Test void deferredIsAnImmutableCouncilResultAndNotAwarded()throws Exception{
  String round=create();openFixture(round);var first=source(round);approveOnline(first);var second=source(round);approveOnline(second);sealOnline(round);assess(first,"2026-10-31");assess(second,"2026-10-31");closeReview(round);var p=new Prepared(round,first,null);var d=draft(p);var m=meeting();
  long evaluation=d.json().path("lines").path("items").get(0).path("evaluationId").asLong();
  m.putArray("deferredOutcomes").addObject().put("evaluationId",""+evaluation).put("reason","Chờ xác minh bổ sung");
  var after=send("POST",vp(d)+"/ket-luan-hop",m,cvToken,d.tag()).expect(201);
  assertThat(after.json().path("lines").path("totalElements").asInt()).isEqualTo(1);
  assertThat(after.json().path("candidates").path("items").findValuesAsText("selection")).contains("deferred");
  assertThat(read(vp(d)).json().path("lines").path("totalElements").asInt()).isEqualTo(2);
  var locked=send("POST",vp(after)+"/xac-nhan",Map.of("reason","Chốt kết quả dời một hồ sơ"),cvToken,after.tag()).expect(200);
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_ung_vien_phien_ban_qd SET ly_do=N'overwrite' WHERE phien_ban_qd_id=?",locked.json().path("id").asLong())).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void meetingCopiesFrozenStudentAndClassSnapshotAndCanRestoreDeferredChoice()throws Exception{
  String round=create();openFixture(round);var a=source(round);approveOnline(a);var b=source(round);approveOnline(b);sealOnline(round);assess(a,"2027-01-31");assess(b,"2027-01-31");closeReview(round);var d=draft(new Prepared(round,a,null));var before=d.json().path("lines").path("items");
  jdbc.update("UPDATE dbo.lop_sinh_hoat SET ma=? WHERE id IN(SELECT lop_khai_bao_id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id IN(?,?))","CHANGED-"+UUID.randomUUID(),a.root,b.root);
  var after=send("POST",vp(d)+"/ket-luan-hop",meeting(),cvToken,d.tag()).expect(201);var lines=after.json().path("lines").path("items");
  for(var line:before){var copy=java.util.stream.StreamSupport.stream(lines.spliterator(),false).filter(l->l.path("evaluationId").equals(line.path("evaluationId"))).findFirst().orElseThrow();assertThat(copy.path("classCode")).isEqualTo(line.path("classCode"));assertThat(copy.path("sha256")).isEqualTo(line.path("sha256"));}
  var m=meeting();m.putArray("deferredOutcomes").addObject().put("evaluationId",before.get(0).path("evaluationId").asText()).put("reason","Chờ xét đợt sau");var deferred=send("POST",vp(after)+"/ket-luan-hop",m,cvToken,after.tag()).expect(201);var restore=meeting();restore.putArray("deferredOutcomes");var restored=send("POST",vp(deferred)+"/ket-luan-hop",restore,cvToken,deferred.tag()).expect(201);assertThat(restored.json().path("lines").path("totalElements").asInt()).isEqualTo(2);
 }
 @Test void sourceSealRejectsMixedSemesterBeforeCouncilDeferral()throws Exception{
  String round=create();openFixture(round);var a=source(round);approveOnline(a);var b=source(round);approveOnline(b);long other=id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'SYNTHETIC DR other semester','20260901','20270131',N'verified',N'SYNTHETIC')","DR-DIFFERENT-"+UUID.randomUUID());jdbc.update("INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) VALUES(?,?,?)",a.sub,other,policy);a.evaluation.put("semesterId",""+other);sealOnline(round);assess(a,"2027-01-31");assess(b,"2027-01-31");if("open".equals(read(round).json().path("status").asText()))action(round,"/dong-nhan-ho-so").expect(200);send("POST",round+"/dong-xet",Map.of("semesterId",""+semester,"reason","Mixed semester source must not seal"),cvToken,read(round+"/dong-xet?semesterId="+semester).tag()).expect(409);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyet_dinh WHERE dot_xet_id=?",Integer.class,Long.parseLong(round.substring(round.lastIndexOf('/')+1)))).isZero();}
 /* Deferred another semester cannot reach council through v2; defence also stays in meeting. */

 @Test void failedContinuationRetainsItsSourceAndReasonInCompletedTargetArchive()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);var received=send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,read(queue(target)).tag()).expect(201);String ctx=received.json().path("items").get(0).path("contextId").asText();String context="/api/ctsv/mghp/ngu-canh-minh-chung/"+ctx;String duty=read(context).json().path("duties").get(0).path("id").asText();var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Yêu cầu làm rõ căn cứ xét tiếp").put("deadline",NOW.plusSeconds(60).toString());issue.putArray("dutyIds").add(duty);var request=send("POST",context+"/yeu-cau",issue,cvToken,read(context).tag()).expect(201);String requestPath="/api/ctsv/mghp/minh-chung/yeu-cau/"+request.json().path("id").asText();TIME.set(NOW.plusSeconds(61));send("POST",requestPath+"/hoan-tat",Map.of("reason","Không nộp giấy trong hạn hợp lệ"),cvToken,read(requestPath).tag()).expect(200);var b=s.source.evaluation.deepCopy();b.put("evidenceContextId",ctx).put("result","khong_dat").put("reason","Không đủ căn cứ tại đợt xét tiếp");b.putArray("criteria");b.putArray("evidence");var e=send("POST","/api/ctsv/mghp/danh-gia",b,cvToken,null).expect(201);send("POST","/api/ctsv/mghp/danh-gia/"+e.json().path("id").asText()+"/xac-nhan",Map.of("reason","Không đủ căn cứ tại đợt xét tiếp"),cvToken,e.tag()).expect(200);
  jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",Long.parseLong(target.substring(target.lastIndexOf('/')+1)));var archive=read(target+"/luu-tru/ho-so/"+s.source.root).json();assertThat(archive.path("fullName").asText()).isEqualTo("Sinh viên kiểm thử");assertThat(archive.path("archiveStatus").asText()).isEqualTo("rejected_hard_copy");assertThat(archive.path("rejectionReason").asText()).isEqualTo("Không đủ căn cứ tại đợt xét tiếp");
 }
 @Test void continuationEndpointChecksCapabilityBeforeTargetExistence()throws Exception{
  for(var token:List.of(svToken,adminToken))send("GET",BASE+"/999999/ho-so-cho-xet-tiep",null,token,null).expect(403);
  send("GET",BASE+"/999999/ho-so-cho-xet-tiep",null,null,null).expect(401);
 }
 record Scenario(String round,Source source,Reply version,long candidate){}
 Scenario scenario()throws Exception{
  String round=create();openFixture(round);var a=source(round);approveOnline(a);var b=source(round);approveOnline(b);sealOnline(round);assess(a,"2027-01-31");assess(b,"2027-01-31");closeReview(round);var d=draft(new Prepared(round,a,null));
  long evaluation=d.json().path("lines").path("items").get(0).path("evaluationId").asLong();long root=jdbc.queryForObject("SELECT ho_so_nguon_id FROM dbo.mghp_danh_gia_dieu_kien WHERE id=?",Long.class,evaluation);Source selected=root==a.root?a:b;
  var n=meeting();n.putArray("deferredOutcomes").addObject().put("evaluationId",""+evaluation).put("reason","Chờ xác minh giấy bổ sung SYNTHETIC DR");
  var after=send("POST",vp(d)+"/ket-luan-hop",n,cvToken,d.tag()).expect(201);var locked=send("POST",vp(after)+"/xac-nhan",Map.of("reason","Chốt Hội đồng SYNTHETIC DR"),cvToken,after.tag()).expect(200);
  long candidate=jdbc.queryForObject("SELECT MIN(id) FROM dbo.mghp_ung_vien_phien_ban_qd WHERE phien_ban_qd_id=? AND trang_thai_lua_chon=N'deferred'",Long.class,locked.json().path("id").asLong());return new Scenario(round,selected,locked,candidate);
 }
 void publicationPrecondition(Scenario s)throws Exception{
  // Explicit signed/publication precondition fixture. This is not a P11/P12 or CA integration test.
  id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,sha256_tap_du_lieu,nguoi_cong_bo_id,thoi_diem_cong_bo) VALUES(?,?,?,?,?)",s.version.json().path("id").asLong(),"DR-PUB-"+UUID.randomUUID(),s.version.json().path("datasetSha256").asText(),actor,NOW.atOffset(ZoneOffset.UTC));
  jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",Long.parseLong(s.round.substring(s.round.lastIndexOf('/')+1)));
 }
 String queue(String round){return round+"/ho-so-cho-xet-tiep";}
 ObjectNode command(long candidate){var n=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString());n.putArray("candidateIds").add(""+candidate);return n;}
 @Test void receiveSameSemesterKeepsSourceAndSupportsReplayAndPrivateHistory()throws Exception{
  var s=scenario();String app="/api/ctsv/mghp/ho-so/"+s.source.root;
  assertThat(send("GET",app,null,svToken,null).expect(200).json().path("councilResult").isNull()).isTrue();
  assertThat(read(app).json().path("councilResult").asText()).isEqualTo("deferred");
  assertThat(send("GET",app+"/lich-su-xet-tiep",null,svToken,null).expect(200).json().path("outcomes").size()).isZero();
  String target=create();assertThat(read(queue(target)).json().path("totalElements").asInt()).isZero();publicationPrecondition(s);
  var draftQueue=read(queue(target));assertThat(draftQueue.json().path("canReceive").asBoolean()).isFalse();assertThat(draftQueue.json().path("totalElements").asInt()).isEqualTo(1);
  send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,draftQueue.tag()).expect(409);openFixture(target);
  var list=read(queue(target));var cmd=command(s.candidate);
  String rootBefore=jdbc.queryForObject("SELECT (SELECT * FROM dbo.mghp_ho_so WHERE id=? FOR JSON PATH)",String.class,s.source.root);
  String sourceHash=s.version.json().path("datasetSha256").asText();
  send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,null).expect(428);
  var received=send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,list.tag()).expect(201);String ctx=received.json().path("items").get(0).path("contextId").asText();
  send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,list.tag()).expect(200);
  var altered=cmd.deepCopy();altered.withArray("candidateIds").add("999999");send("POST",target+"/tiep-nhan-xet-tiep",altered,cvToken,list.tag()).expect(409);
  send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,read(queue(target)).tag()).expect(409);
  assertThat(jdbc.queryForObject("SELECT (SELECT * FROM dbo.mghp_ho_so WHERE id=? FOR JSON PATH)",String.class,s.source.root)).isEqualTo(rootBefore);
  assertThat(read(vp(s.version)).json().path("datasetSha256").asText()).isEqualTo(sourceHash);
  var newList=read("/api/ctsv/mghp/ho-so?roundId="+target.substring(target.lastIndexOf('/')+1)).json().path("items");assertThat(newList.size()).isEqualTo(1);assertThat(newList.get(0).path("status").asText()).isEqualTo("processing");assertThat(newList.get(0).path("continuationContextId").asText()).isEqualTo(ctx);
  assertThat(read("/api/ctsv/mghp/ho-so?roundId="+s.round.substring(s.round.lastIndexOf('/')+1)).json().path("items").get(0).path("continuation").asBoolean()).isFalse();
  var own=send("GET",app,null,svToken,null).expect(200).json();assertThat(own.path("status").asText()).isEqualTo("processing");
  var history=send("GET",app+"/lich-su-xet-tiep",null,svToken,null).expect(200).json();assertThat(history.path("outcomes").get(0).path("councilResult").asText()).isEqualTo("deferred");assertThat(history.path("items").size()).isEqualTo(1);
  send("GET","/api/ctsv/mghp/ngu-canh-minh-chung/"+ctx,null,adminToken,null).expect(403);
  String other=identity("sv")[1];send("GET",app+"/lich-su-xet-tiep",null,other,null).expect(404);
 }
 @Test void atomicBatchAndConcurrentReceptionHaveOneWinner()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);var q=read(queue(target));var bad=command(s.candidate);bad.withArray("candidateIds").add("999999");
  send("POST",target+"/tiep-nhan-xet-tiep",bad,cvToken,q.tag()).expect(409);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_luot_xet_tiep WHERE danh_gia_nguon_id=?",Integer.class,s.version.json().path("candidates").path("items").get(0).path("evaluationId").asLong())).isZero();
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);try{var a=pool.submit(()->send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,q.tag()));var b=pool.submit(()->send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,q.tag()));var statuses=List.of(a.get().status,b.get().status);assertThat(statuses).contains(201);assertThat(statuses.stream().filter(x->x==201).count()).isEqualTo(1);assertThat(statuses).allMatch(x->x==201||x==412||x==409);}finally{pool.shutdownNow();}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_luot_xet_tiep WHERE ung_vien_nguon_id=?",Integer.class,s.candidate)).isEqualTo(1);
 }

 @Test void targetGuardsRejectWrongSemesterPolicyDeadlineAndClosedStage()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);long targetId=Long.parseLong(target.substring(target.lastIndexOf('/')+1));var cmd=command(s.candidate);
  long other=id("INSERT dbo.hoc_ky(ma,ten) VALUES(?,N'SYNTHETIC other DR')","DR-OTHER-"+UUID.randomUUID());
  jdbc.update("UPDATE dbo.mghp_dot_xet SET hoc_ky_id=? WHERE id=?",other,targetId);
  assertThat(read(queue(target)).json().path("totalElements").asInt()).isZero();send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,read(queue(target)).tag()).expect(409);
  jdbc.update("UPDATE dbo.mghp_dot_xet SET hoc_ky_id=?,han_nop=? WHERE id=?",semester,NOW.minusSeconds(1).atOffset(ZoneOffset.UTC),targetId);
  assertThat(read(queue(target)).json().path("canReceive").asBoolean()).isFalse();send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,read(queue(target)).tag()).expect(409);
  jdbc.update("UPDATE dbo.mghp_dot_xet SET han_nop=? WHERE id=?",NOW.plusSeconds(600).atOffset(ZoneOffset.UTC),targetId);
  jdbc.update("DELETE dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=?",targetId);send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,read(queue(target)).tag()).expect(409);
  jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",targetId,policy);
  jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'closed' WHERE id=?",targetId);send("POST",target+"/tiep-nhan-xet-tiep",cmd,cvToken,read(queue(target)).tag()).expect(409);
 }
 @Test void notificationFailureRollsBackContextDutiesLinkAndRoundFence()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);var q=read(queue(target));long roots=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=?",Long.class,s.source.root);
  jdbc.execute("CREATE OR ALTER TRIGGER dbo.tr_dr_test_notice_fault ON dbo.thong_bao AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE tieu_de=N'Hồ sơ đã được tiếp nhận xét tiếp') THROW 51998,N'SYNTHETIC DR notice failure',1; END");
  try{send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,q.tag()).expect(500);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=?",Long.class,s.source.root)).isEqualTo(roots);assertThat(read(queue(target)).tag()).isEqualTo(q.tag());assertThat(read(queue(target)).json().path("totalElements").asInt()).isEqualTo(1);}finally{jdbc.execute("DROP TRIGGER IF EXISTS dbo.tr_dr_test_notice_fault");}
 }
 @Test void continuationUsesExistingPaperWithoutCopyingApprovalAndSealsAsV2()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);var receive=send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,read(queue(target)).tag()).expect(201);String ctxId=receive.json().path("items").get(0).path("contextId").asText(),ctx="/api/ctsv/mghp/ngu-canh-minh-chung/"+ctxId;
  var context=read(ctx).json();assertThat(context.path("duties").size()).isEqualTo(1);assertThat(context.path("evaluations").size()).isZero();assertThat(context.path("duties").get(0).path("status").asText()).isEqualTo("needed");
  var body=s.source.evaluation.deepCopy();body.put("evidenceContextId",ctxId).put("result","dat").putNull("reason").put("timeEvidence","Xét tiếp trên giấy được kiểm lại, cùng học kỳ");((ObjectNode)body.path("criteria").get(0)).put("result","dat").putNull("note");body.putArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to","2027-01-31").put("evidence","Căn cứ cùng kỳ");body.putArray("evidence");
  var draft=send("POST","/api/ctsv/mghp/danh-gia",body,cvToken,null).expect(201);String assessment="/api/ctsv/mghp/danh-gia/"+draft.json().path("id").asText();send("POST",assessment+"/xac-nhan",Collections.singletonMap("reason",null),cvToken,draft.tag()).expect(409);
  String duty=context.path("duties").get(0).path("id").asText();var adoption=JSON.createObjectNode().put("documentId",""+s.source.doc).put("reason","Rà soát lại căn cứ hiện có, không kế thừa phê duyệt").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2026-09-01").put("proofUntil","2027-01-31");var checks=adoption.putArray("checkIds");for(var row:jdbc.queryForList("SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",s.source.doc))checks.add(row.get("id").toString());
  var accepted=send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+duty+"/xac-nhan-giay-cu",adoption,cvToken,read(ctx).tag()).expect(201);String confirmation=accepted.json().path("confirmationId").asText();
  body.putArray("evidence").addObject().put("documentId",""+s.source.doc).putNull("criterionId").put("confirmationId",confirmation).put("from","2026-09-01").put("to","2027-01-31").put("result","dat").putNull("reason");send("PUT",assessment,body,cvToken,read(assessment).tag()).expect(200);send("POST",assessment+"/xac-nhan",Collections.singletonMap("reason",null),cvToken,read(assessment).tag()).expect(200);
  String oldHash=read(vp(s.version)).json().path("datasetSha256").asText();sealOnline(target);closeReview(target);var decision=send("POST","/api/ctsv/mghp/quyet-dinh",decision(target),cvToken,null).expect(201);assertThat(decision.json().path("lines").path("totalElements").asInt()).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT giao_thuc_nguon FROM dbo.mghp_dot_xet WHERE id=?",Integer.class,Long.parseLong(target.substring(target.lastIndexOf('/')+1)))).isEqualTo(2);
  assertThat(read(vp(s.version)).json().path("datasetSha256").asText()).isEqualTo(oldHash);send("PUT",assessment,body,cvToken,read(assessment).tag()).expect(409);
 }
 @Test void deferredAgainUsesTheSameRootAndPinsTheSecondRoundsSource()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);var receive=send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,read(queue(target)).tag()).expect(201);String ctxId=receive.json().path("items").get(0).path("contextId").asText(),ctx="/api/ctsv/mghp/ngu-canh-minh-chung/"+ctxId;
  var context=read(ctx).json();assertThat(context.path("duties").size()).isEqualTo(1);assertThat(context.path("evaluations").size()).isZero();assertThat(context.path("duties").get(0).path("status").asText()).isEqualTo("needed");
  var body=s.source.evaluation.deepCopy();body.put("evidenceContextId",ctxId).put("result","dat").putNull("reason").put("timeEvidence","Xét tiếp trên giấy được kiểm lại, cùng học kỳ");((ObjectNode)body.path("criteria").get(0)).put("result","dat").putNull("note");body.putArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to","2027-01-31").put("evidence","Căn cứ cùng kỳ");body.putArray("evidence");
  var draft=send("POST","/api/ctsv/mghp/danh-gia",body,cvToken,null).expect(201);String assessment="/api/ctsv/mghp/danh-gia/"+draft.json().path("id").asText();send("POST",assessment+"/xac-nhan",Collections.singletonMap("reason",null),cvToken,draft.tag()).expect(409);
  String duty=context.path("duties").get(0).path("id").asText();var adoption=JSON.createObjectNode().put("documentId",""+s.source.doc).put("reason","Rà soát lại căn cứ hiện có, không kế thừa phê duyệt").put("expiryKind","none").putNull("issuedOn").putNull("expiresOn").put("proofFrom","2026-09-01").put("proofUntil","2027-01-31");var checks=adoption.putArray("checkIds");for(var row:jdbc.queryForList("SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",s.source.doc))checks.add(row.get("id").toString());
  var accepted=send("POST","/api/ctsv/mghp/minh-chung/nghia-vu/"+duty+"/xac-nhan-giay-cu",adoption,cvToken,read(ctx).tag()).expect(201);String confirmation=accepted.json().path("confirmationId").asText();
  body.putArray("evidence").addObject().put("documentId",""+s.source.doc).putNull("criterionId").put("confirmationId",confirmation).put("from","2026-09-01").put("to","2027-01-31").put("result","dat").putNull("reason");send("PUT",assessment,body,cvToken,read(assessment).tag()).expect(200);send("POST",assessment+"/xac-nhan",Collections.singletonMap("reason",null),cvToken,read(assessment).tag()).expect(200);
  String oldHash=read(vp(s.version)).json().path("datasetSha256").asText();var ordinary=source(target);approveOnline(ordinary);sealOnline(target);assess(ordinary,"2027-01-31");closeReview(target);var decision=send("POST","/api/ctsv/mghp/quyet-dinh",decision(target),cvToken,null).expect(201);assertThat(decision.json().path("lines").path("totalElements").asInt()).isEqualTo(2);
  assertThat(jdbc.queryForObject("SELECT giao_thuc_nguon FROM dbo.mghp_dot_xet WHERE id=?",Integer.class,Long.parseLong(target.substring(target.lastIndexOf('/')+1)))).isEqualTo(2);
  assertThat(read(vp(s.version)).json().path("datasetSha256").asText()).isEqualTo(oldHash);send("PUT",assessment,body,cvToken,read(assessment).tag()).expect(409);
  var m=meeting();m.putArray("deferredOutcomes").addObject().put("evaluationId",draft.json().path("id").asText()).put("reason","SYNTHETIC dời tiếp đúng hồ sơ, không tạo root mới");var after=send("POST",vp(decision)+"/ket-luan-hop",m,cvToken,decision.tag()).expect(201);var locked=send("POST",vp(after)+"/xac-nhan",Map.of("reason","Chốt nguồn lần hai"),cvToken,after.tag()).expect(200);long candidate=jdbc.queryForObject("SELECT MIN(id) FROM dbo.mghp_ung_vien_phien_ban_qd WHERE phien_ban_qd_id=? AND trang_thai_lua_chon=N'deferred'",Long.class,locked.json().path("id").asLong());publicationPrecondition(new Scenario(target,s.source,locked,candidate));String next=create();openFixture(next);var receivedAgain=send("POST",next+"/tiep-nhan-xet-tiep",command(candidate),cvToken,read(queue(next)).tag()).expect(201).json().path("items").get(0);assertThat(receivedAgain.path("applicationId").asLong()).isEqualTo(s.source.root);assertThat(receivedAgain.path("sourceRoundId").asLong()).isEqualTo(Long.parseLong(target.substring(target.lastIndexOf('/')+1)));assertThat(receivedAgain.path("contextId").asText()).isNotEqualTo(ctxId);assertThat(read("/api/ctsv/mghp/ho-so/"+s.source.root+"/lich-su-xet-tiep").json().path("items").size()).isEqualTo(2);
 }

 @Test void specialistWhoAlsoHasStudentIdentityCanReceiveOtherStudentsDossiers()throws Exception{
  var s=scenario();publicationPrecondition(s);String target=create();openFixture(target);long student=id("INSERT dbo.sinh_vien(mssv,ho_ten,nguoi_dung_id) VALUES(?,N'SYNTHETIC CV student',?)","DR-CV-SV-"+UUID.randomUUID(),actor);
  try{send("POST",target+"/tiep-nhan-xet-tiep",command(s.candidate),cvToken,read(queue(target)).tag()).expect(201);}finally{jdbc.update("UPDATE dbo.sinh_vien SET nguoi_dung_id=NULL WHERE id=?",student);}
 }

}
