package pbl6.ctsv.auth;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import static org.assertj.core.api.Assertions.*;


import java.net.http.HttpClient;import javax.sql.DataSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
/** REAL HTTPS/Auth/SQL/JPA. CA and storage beans are unused test doubles; no external call in reports. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=ReportsHttpIT.Config.class,
 properties={"ctsv.auth.enabled=true","ctsv.auth.login-rate-limit-enabled=false","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","ctsv.mghp.applications.enabled=true","ctsv.files.enabled=true","ctsv.files.reconciliation.enabled=false","ctsv.mghp.signing.enabled=true","ctsv.mghp.signing.worker.enabled=false","ctsv.mghp.publication.worker.enabled=false","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="reports.test.enabled",matches="true")
class ReportsHttpIT {
 @Configuration(proxyBeanMethods=false) @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),@ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {
  @Bean DataSource source()throws Exception{return pbl6.ctsv.mghp.reports.ReportsDatabase.migrate();}
  @Bean pbl6.ctsv.shared.files.PrivateFileStorage privateStorage(){return new SigningHttpIT.StorageStub();}
  @Bean @Primary pbl6.ctsv.mghp.service.signing.SigningProvider testSigningProvider(){return new SigningHttpIT.ProviderStub();}
 }
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;@Autowired org.springframework.transaction.PlatformTransactionManager manager;
 SigningHttpIT f;String cv,pp,pht,sv,svOther,admin;long cvId,svId,semester,active,finished,unpublished,ethnic,unit,cohort,cls,policy;
 String summary="/api/ctsv/mghp/bao-cao/tong-quan?view=",detail="/api/ctsv/mghp/bao-cao/ho-so?view=";
 @BeforeAll void setup()throws Exception{
  f=new SigningHttpIT();f.port=port;f.jdbc=jdbc;f.http=HttpClient.newBuilder().sslContext(AuthHttpIT.testTls).build();var a=f.identity("mghp_chuyen_vien");cvId=Long.parseLong(a[0]);cv=a[1];pp=f.identity("mghp_pho_phong")[1];pht=f.identity("mghp_pho_hieu_truong")[1];a=f.identity("sv");sv=a[1];svId=jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE nguoi_dung_id=?",Long.class,Long.parseLong(a[0]));admin=f.identity("admin")[1];
  String marker="RPT-"+UUID.randomUUID();semester=f.id("INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc) VALUES(?,N'Kỳ báo cáo SYNTHETIC',N'2026-2027','20260901','20270131')",marker);
  active=round("draft",marker+"-active");finished=round("draft",marker+"-finished");unpublished=round("draft",marker+"-unpublished");
  long root=f.id("INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(?,?,N'initial',?)",finished,marker,cvId);
  long version=f.id("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,sha256_tap_du_lieu,so_dong,nguoi_tao_id) VALUES(?,1,N'locked',N'after_meeting',?,0,?)",root,"a".repeat(64),cvId);
  f.id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,nguoi_cong_bo_id,thoi_diem_cong_bo,sha256_tap_du_lieu) VALUES(?,?,?,SYSUTCDATETIME(),?)",version,marker,cvId,"a".repeat(64));
  ethnic=f.id("INSERT dbo.dan_toc(ten) VALUES(N'RPT SYNTHETIC')");unit=f.id("INSERT dbo.don_vi(ma,ten) VALUES(?,N'Khoa hiện tại khác snapshot')",marker);cohort=f.id("INSERT dbo.khoa_hoc(ma) VALUES(?)",marker);cls=f.id("INSERT dbo.lop_sinh_hoat(ma,khoa_hoc_id,khoa_quan_ly_id) VALUES(?,?,?)",marker,cohort,unit);
  long parent=jdbc.queryForObject("SELECT id FROM dbo.mghp_chinh_sach WHERE ma=N'M2'",Long.class);int rev=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=?",Integer.class,parent);
  policy=f.id("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac) VALUES(?,?,N'RPT SYNTHETIC',1,N'hoc_phi_chuong_trinh_chinh','20260101',N'draft',N'da_doi_chieu_nguon')",parent,rev);
  jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=SYSUTCDATETIME() WHERE id=?",policy);
  for(long round:List.of(active,finished,unpublished))jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,policy);
  jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'closed' WHERE id=?",active);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id IN(?,?)",finished,unpublished);
  var otherIdentity=f.identity("sv");svOther=otherIdentity[1];long otherUser=Long.parseLong(otherIdentity[0]);long otherStudent=jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE nguoi_dung_id=?",Long.class,otherUser);
  application(finished,"rejected",otherStudent,1);application(active,"submitted",svId,1);
  long winner=application(finished,"approved",svId,1);long source=jdbc.queryForObject("SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Long.class,winner);long process=jdbc.queryForObject("SELECT qua_trinh_hoc_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,winner);
  long evaluation=f.id("INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,phien_ban_ho_so_nguon_id,ho_so_nguon_id,so_phien_ban_danh_gia,ma_pham_vi,ket_qua,dot_xet_id) VALUES(?,?,?,?,?,?,1,N'hoc_phi_chuong_trinh_chinh',N'dat',?)",svId,process,semester,policy,source,winner,finished);
  long period=f.id("INSERT dbo.mghp_khoang_du_dieu_kien(danh_gia_dieu_kien_id,ngay_bat_dau,ngay_ket_thuc) VALUES(?,'20260901','20261031')",evaluation);
  f.id("INSERT dbo.mghp_ung_vien_phien_ban_qd(phien_ban_qd_id,danh_gia_dieu_kien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,ty_le_giam_luc_chot,ngay_du_dieu_kien_tu,ngay_du_dieu_kien_den,trang_thai_lua_chon,khoang_du_dieu_kien_id) VALUES(?,?,?,?,N'hoc_phi_chuong_trinh_chinh',1,'20260901','20261031',N'fully_selected',?)",version,evaluation,process,semester,period);
 }
 long round(String state,String code){return f.id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'RPT SYNTHETIC',?,?)",code,semester,state);}
 long application(long round,String state,long student,int revision){
  return application(round,state,student,revision,()->{});
 }
 long application(long round,String state,long student,int revision,Runnable beforeSubmission){
  String code="RPT-"+UUID.randomUUID();long user=jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?",Long.class,student);long process=f.id("INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,ma_qua_trinh_hoc) VALUES(?,?)",student,code);
  long app=f.id("INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) SELECT ?,?,?,?,?,?,?",code,round,student,process,jdbc.queryForObject("SELECT chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Long.class,policy),policy,state);
  beforeSubmission.run();
  long submission=f.id("INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,ten_khoa_luc_nop,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao) VALUES(?,?,?,SYSUTCDATETIME(),N'initial',?,?,NEWID(),N'Nguyễn Sinh Viên',N'000000000000','20050101',N'Đà Nẵng',N'NAM',?,?,N'RPT-SV',?,?,N'Khoa lúc nộp',N'SYNTHETIC',N'0900000000')",app,revision,user,round,policy,ethnic,cls,cohort,unit);
  // Initial submission audit is retained when later approval/rejection changes the root.
  jdbc.update("INSERT dbo.mghp_nhat_ky_ho_so(ho_so_id,phien_ban_ho_so_id,nguoi_thao_tac_id,loai_chu_the_thao_tac,hanh_dong,trang_thai_moi,thoi_diem_tao) VALUES(?,?,?,N'user',N'submit_application',N'submitted',SYSUTCDATETIME())",app,submission,user);return app;
 }
 @AfterAll void close(){if(f!=null&&f.http!=null)f.http.close();}
 @Test void liveRolesAndLeadershipSourceScope()throws Exception{
  for(String token:List.of(pp,pht)){
   var menu=f.call("GET","/api/ctsv/nen-tang/toi/quyen-giao-dien",null,token,null).expect(200);assertThat(menu.body().path("mghpLeadershipReports").asBoolean()).isTrue();
   f.call("GET",summary+"operations",null,token,null).expect(403);
   var r=f.call("GET",summary+"results&semesterId="+semester,null,token,null).expect(200);
   assertThat(r.body().path("rounds").size()).isEqualTo(1);assertThat(r.body().path("rounds").get(0).path("id").asText()).isEqualTo(""+finished);java.time.Instant.parse(r.body().path("rounds").get(0).path("publishedAt").asText());assertThat(r.body().path("stages").size()).isZero();assertThat(r.body().toString()).doesNotContain("timeline","opensAt","so_cccd");
   f.call("GET",summary+"results&roundId="+active,null,token,null).expect(404);f.call("GET",summary+"results&roundId="+unpublished,null,token,null).expect(404);
  }
  for(String token:List.of(sv,admin))f.call("GET",summary+"results",null,token,null).expect(403);
  f.call("GET",summary+"operations",null,null,null).expect(401);
 }
 @Test void filterOptionsAreScopedAndQueriesStrict()throws Exception{
  var rows=f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=reports&size=100",null,pp,null).expect(200).body().path("items");assertThat(rows.findValuesAsText("id")).contains(""+finished).doesNotContain(""+active,""+unpublished);
  for(String query:List.of("&facultyId=1","&cohortId=1","&view=results","&roundId=0","&compareRoundIds=1,1","&semesterId=abc"))f.call("GET",summary+"operations"+query,null,cv,null).expect(400);
 }
 @Test void sqlCountsDrillDownAndMissingActualStayConsistent()throws Exception{
  var r=f.call("GET",summary+"operations&roundId="+finished,null,cv,null).expect(200);var body=r.body();assertThat(body.path("totals").path("applicationCount").asInt()).isEqualTo(2);assertThat(body.path("totals").path("studentCount").asInt()).isEqualTo(2);assertThat(body.path("totals").path("grantedStudentCount").asInt()).isEqualTo(1);assertThat(body.path("totals").path("grantRate").decimalValue()).isEqualByComparingTo("50.0");assertThat(body.path("faculties").get(0).path("label").asText()).isEqualTo("Khoa lúc nộp");assertThat(body.path("rounds").get(0).path("completedAt").isNull()).isTrue();
  var d=f.call("GET",detail+"operations&roundId="+finished+"&stage=rejected&size=1&expectedDataHash="+body.path("dataHash").asText(),null,cv,null).expect(200).body();assertThat(d.path("totalElements").asInt()).isEqualTo(1);assertThat(d.path("items").get(0).path("stage").asText()).isEqualTo("rejected");assertThat(d.toString()).doesNotContain("000000000000","0900000000","SYNTHETIC\",\"address");
  f.call("GET",detail+"operations&roundId="+finished+"&expectedDataHash="+"0".repeat(64),null,cv,null).expect(409);
  assertThat(f.call("GET",detail+"operations&roundId="+finished+"&q=no-match",null,cv,null).expect(200).body().path("totalElements").asInt()).isZero();
 }
 @Test void yearFiltersCompareAndStableReadsHaveRealSqlEvidence()throws Exception{
  var r=f.call("GET",summary+"operations&academicYear=2026-2027&semesterId="+semester+"&compareRoundIds="+active+","+finished,null,cv,null).expect(200);assertThat(r.body().path("rounds").size()).isEqualTo(2);assertThat(r.body().path("totals").path("studentCount").asInt()).isEqualTo(2);assertThat(r.body().path("totals").path("applicationCount").asInt()).isEqualTo(3);
  String hash=r.body().path("dataHash").asText();assertThat(f.call("GET",summary+"operations&academicYear=2026-2027&semesterId="+semester+"&compareRoundIds="+active+","+finished,null,cv,null).expect(200).body().path("dataHash").asText()).isEqualTo(hash);
 }
 @Test void historicalSubmissionDoesNotFollowStudentToAnotherReceivingRound()throws Exception{
  long next=round("draft","RPT-HISTORY-"+UUID.randomUUID());jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",next,policy);
  long app=jdbc.queryForObject("SELECT id FROM dbo.mghp_ho_so WHERE dot_xet_id=?",Long.class,active);
  jdbc.update("""
   INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,ten_khoa_luc_nop,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
   SELECT ho_so_id,2,nguoi_nop_id,SYSUTCDATETIME(),N'initial',?,phien_ban_chinh_sach_ke_khai_id,NEWID(),N'Tên trong bản nộp đợt sau',so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,N'Khoa trong đợt sau',dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=? AND lan_sua_doi=1
   """,next,app);
  var old=f.call("GET",detail+"operations&roundId="+active,null,cv,null).expect(200).body().path("items").get(0);
  assertThat(old.path("fullName").asText()).isEqualTo("Nguyễn Sinh Viên");assertThat(old.path("facultyName").asText()).isEqualTo("Khoa lúc nộp");
  var latest=f.call("GET",detail+"operations&roundId="+next,null,cv,null).expect(200).body().path("items").get(0);assertThat(latest.path("fullName").asText()).isEqualTo("Tên trong bản nộp đợt sau");
 }
 @Test void crossYearTrendsKeepDistinctStudentsAcrossSemesters()throws Exception{
  String code="RPT-PREVIOUS-"+UUID.randomUUID();long previous=f.id("INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc) VALUES(?,N'Kỳ trước SYNTHETIC',N'2025-2026','20250901','20260131')",code);
  long round=f.id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'RPT kỳ trước SYNTHETIC',?,N'draft')",code,previous);jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,policy);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",round);
  long root=f.id("INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(?,?,N'initial',?)",round,code,cvId);long version=f.id("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,sha256_tap_du_lieu,so_dong,nguoi_tao_id) VALUES(?,1,N'locked',N'after_meeting',?,0,?)",root,"a".repeat(64),cvId);f.id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,nguoi_cong_bo_id,thoi_diem_cong_bo,sha256_tap_du_lieu) VALUES(?,?,?,SYSUTCDATETIME(),?)",version,code,cvId,"a".repeat(64));application(round,"rejected",svId,1);
  var d=f.call("GET",summary+"operations&compareRoundIds="+finished+","+round,null,cv,null).expect(200).body();assertThat(d.path("semesters").size()).isEqualTo(2);assertThat(d.path("totals").path("studentCount").asInt()).isEqualTo(2);assertThat(d.path("semesters").findValues("studentCount").stream().mapToInt(x->x.asInt()).sum()).isGreaterThan(2);
  var result=f.call("GET",summary+"results&semesterId="+previous,null,pht,null).expect(200).body();assertThat(result.path("semesters").get(0).path("academicYear").asText()).isEqualTo("2025-2026");assertThat(result.path("totals").path("studentCount").asInt()).isEqualTo(1);assertThat(result.path("totals").path("notGrantedStudentCount").asInt()).isEqualTo(1);
 }
 @Test void concurrentReadWaitsForAtomicSourceCommit()throws Exception{
  long target=round("draft","RPT-CONCURRENT-"+UUID.randomUUID());jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",target,policy);
  var inserted=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var reading=new java.util.concurrent.CountDownLatch(1);
  try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
   var writer=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(manager).execute(s->application(target,"submitted",svId,1,()->{inserted.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("read did not start");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}})));
   assertThat(inserted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();var reader=pool.submit(()->{reading.countDown();return f.call("GET",detail+"operations&roundId="+target,null,cv,null);});assertThat(reading.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();release.countDown();writer.get(15,java.util.concurrent.TimeUnit.SECONDS);
   var d=reader.get(20,java.util.concurrent.TimeUnit.SECONDS).expect(200).body();assertThat(d.path("totalElements").asInt()).isEqualTo(1);assertThat(d.path("items").get(0).path("fullName").asText()).isEqualTo("Nguyễn Sinh Viên");
  }finally{release.countDown();}
 }
 @Test void publicationCounterRequiresCurrentResultAndArchiveLinksStayScoped()throws Exception{
  var before=f.call("GET",summary+"operations&roundId="+finished,null,cv,null).expect(200).body();
  assertThat(before.path("totals").path("selectedStudentCount").asInt()).isEqualTo(1);assertThat(before.path("totals").path("publishedStudentCount").asInt()).isZero();
  var selected=f.call("GET",detail+"operations&roundId="+finished+"&outcome=selected",null,cv,null).expect(200).body().path("items");assertThat(selected.size()).isEqualTo(1);
  var href=selected.get(0).path("applicationUrl").asText();assertThat(href).contains("archiveRound="+finished,"archiveApplication="+selected.get(0).path("applicationId").asText());
  f.call("GET",detail+"results&roundId="+finished,null,pp,null).expect(200).body().path("items").forEach(item->assertThat(item.path("applicationUrl").isNull()).isTrue());
  var src=jdbc.queryForMap("SELECT TOP(1) e.id evaluationId,e.sinh_vien_id studentId,e.qua_trinh_hoc_id processId,c.phien_ban_qd_id versionId FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_ung_vien_phien_ban_qd c ON c.danh_gia_dieu_kien_id=e.id WHERE e.dot_xet_id=?",finished);
  long line=f.id("INSERT dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,danh_gia_dieu_kien_id,ma_pham_vi,loai_thao_tac) VALUES(?,?,?,?,?,?,N'hoc_phi_chuong_trinh_chinh',N'apply')",src.get("versionId"),svId,src.get("processId"),semester,policy,src.get("evaluationId"));
  f.id("INSERT dbo.mghp_ket_qua_hoc_ky(ma_ket_qua_huong,lan_sua_doi,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,dong_qd_id,danh_gia_dieu_kien_id,loai_thao_tac,la_ban_hien_hanh,trang_thai) VALUES(?,1,?,?,?,N'hoc_phi_chuong_trinh_chinh',?,?,N'apply',1,N'published')","P14-"+UUID.randomUUID(),svId,src.get("processId"),semester,line,src.get("evaluationId"));
  var after=f.call("GET",summary+"operations&roundId="+finished,null,cv,null).expect(200).body();assertThat(after.path("totals").path("publishedStudentCount").asInt()).isEqualTo(1);
  f.call("GET",detail+"operations&roundId="+finished+"&expectedDataHash="+before.path("dataHash").asText(),null,cv,null).expect(409);
  assertThat(f.call("GET",detail+"operations&roundId="+finished+"&outcome=published",null,cv,null).expect(200).body().path("totalElements").asInt()).isEqualTo(1);
 }
 @Test void publicationInboxHasActionAndOwnerOnlyReadIsIdempotent()throws Exception{
  long owner=jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?",Long.class,svId);
  long notice=f.id("INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,loai_doi_tuong,doi_tuong_id,url_thao_tac,trang_thai,thoi_diem_cong_bo,thoi_diem_tao) VALUES(N'MGHP',N'P14 công bố SYNTHETIC',N'Kết quả mới',N'mghp_cong_bo',N'1',N'/mghp/ket-qua-cua-toi',N'published',SYSUTCDATETIME(),SYSUTCDATETIME())");
  jdbc.update("INSERT dbo.nguoi_nhan_thong_bao(thong_bao_id,nguoi_dung_id,thoi_diem_tao) VALUES(?,?,SYSUTCDATETIME())",notice,owner);
  var rows=f.call("GET","/api/ctsv/toi/thong-bao?unreadOnly=true",null,sv,null).expect(200).body().path("items");
  var found=java.util.stream.StreamSupport.stream(rows.spliterator(),false).filter(n->n.path("id").asText().equals(""+notice)).findFirst().orElseThrow();assertThat(found.path("actionUrl").asText()).isEqualTo("/mghp/ket-qua-cua-toi");
  f.call("PUT","/api/ctsv/toi/thong-bao/"+notice+"/da-doc",null,cv,null).expect(404);
  f.call("PUT","/api/ctsv/toi/thong-bao/"+notice+"/da-doc",null,svOther,null).expect(404);
  assertThat(f.call("GET","/api/ctsv/toi/thong-bao?unreadOnly=false",null,svOther,null).expect(200).body().path("items").findValuesAsText("id")).doesNotContain(""+notice);
  var first=f.call("PUT","/api/ctsv/toi/thong-bao/"+notice+"/da-doc",null,sv,null).expect(200).body().path("readAt").asText();
  assertThat(f.call("PUT","/api/ctsv/toi/thong-bao/"+notice+"/da-doc",null,sv,null).expect(200).body().path("readAt").asText()).isEqualTo(first);
 }
}
