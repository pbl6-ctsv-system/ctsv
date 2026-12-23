package pbl6.ctsv.auth;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.service.publication.PublicationWorker;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import pbl6.ctsv.mghp.service.signing.SigningWorker;
import static org.assertj.core.api.Assertions.*;


import javax.sql.DataSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
/** REAL HTTPS/JWT/SQL/JPA; external CA/storage unused stubs, never claimed integration. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=RoundArchiveHttpIT.Config.class,
 properties={"ctsv.auth.enabled=true","ctsv.auth.login-rate-limit-enabled=false","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","ctsv.mghp.applications.enabled=true","ctsv.files.enabled=true","ctsv.files.reconciliation.enabled=false","ctsv.mghp.signing.enabled=true","ctsv.mghp.signing.worker.enabled=false","ctsv.mghp.publication.worker.enabled=false","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="archive.test.enabled",matches="true")
class RoundArchiveHttpIT {
 @Configuration(proxyBeanMethods=false) @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),@ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {
  @Bean DataSource source()throws Exception{return pbl6.ctsv.mghp.application.RoundArchiveDatabase.migrate();}
  @Bean pbl6.ctsv.shared.files.PrivateFileStorage privateStorage(){return new SigningHttpIT.StorageStub();}
  @Bean @Primary pbl6.ctsv.mghp.service.signing.SigningProvider testSigningProvider(){return new SigningHttpIT.ProviderStub();}
 }
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;@Autowired org.springframework.transaction.PlatformTransactionManager manager;
 @Autowired pbl6.ctsv.shared.files.ManagedFiles files;@Autowired pbl6.ctsv.mghp.service.signing.SigningWorker signing;
 @Autowired pbl6.ctsv.mghp.service.signing.SigningProvider provider;@Autowired pbl6.ctsv.mghp.service.publication.PublicationWorker portal;
 ReportsHttpIT seed;SigningHttpIT f;long app,otherPolicy;String base;
 @BeforeAll void setup()throws Exception{
  seed=new ReportsHttpIT();seed.port=port;seed.jdbc=jdbc;seed.manager=manager;seed.setup();f=seed.f;
  app=jdbc.queryForObject("SELECT id FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'approved'",Long.class,seed.finished);
  long parent=jdbc.queryForObject("SELECT id FROM dbo.mghp_chinh_sach WHERE ma=N'M9'",Long.class);int revision=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=?",Integer.class,parent);
  otherPolicy=f.id("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac) VALUES(?,?,N'ARCHIVE M9 SYNTHETIC',0.25,N'hoc_phi_chuong_trinh_chinh','20260101',N'draft',N'da_doi_chieu_nguon')",parent,revision);
  jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=SYSUTCDATETIME() WHERE id=?",otherPolicy);
  base="/api/ctsv/mghp/dot-xet/"+seed.finished+"/luu-tru";
 }
 @AfterAll void close(){if(seed!=null)seed.close();}
 @Test void multiplePoliciesForOneStudentAreNotCountedAsMultipleStudents()throws Exception{
  long round=seed.round("draft","ARC-MULTI-M-"+UUID.randomUUID());for(long policy:List.of(seed.policy,otherPolicy))jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,policy);
  long m2=seed.application(round,"approved",seed.svId,1);long parent=jdbc.queryForObject("SELECT chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Long.class,otherPolicy);
  long m9=f.id("INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) SELECT ?,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,?,?,N'approved' FROM dbo.mghp_ho_so WHERE id=?","ARC-M9-"+UUID.randomUUID(),parent,otherPolicy,m2);
  jdbc.update("""
   INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
   SELECT ?,1,nguoi_nop_id,SYSUTCDATETIME(),N'initial',dot_tiep_nhan_id,?,NEWID(),ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=? AND lan_sua_doi=1
   """,m9,otherPolicy,m2);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",round);
  var b=f.call("GET","/api/ctsv/mghp/dot-xet/"+round+"/luu-tru",null,seed.cv,null).expect(200).body();assertThat(b.path("totals").path("applicationCount").asInt()).isEqualTo(2);assertThat(b.path("totals").path("studentCount").asInt()).isEqualTo(1);
  var rows=f.call("GET","/api/ctsv/mghp/dot-xet/"+round+"/luu-tru/ho-so",null,seed.cv,null).expect(200).body();assertThat(rows.path("items").findValuesAsText("policyCode")).containsExactlyInAnyOrder("M2","M9");
 }
 @Test void completedContextCountsAndLegacyMissingActual()throws Exception{
  var b=f.call("GET",base,null,seed.cv,null).expect(200).body();
  assertThat(b.path("round").path("status").asText()).isEqualTo("completed");
  assertThat(b.path("round").path("completedAt").isNull()).isTrue();
  assertThat(b.path("totals").path("applicationCount").asInt()).isEqualTo(2);
  assertThat(b.path("totals").path("studentCount").asInt()).isEqualTo(2);
  assertThat(b.path("totals").path("selectedStudentCount").asInt()).isEqualTo(1);
  assertThat(b.path("policyVersions").get(0).path("policyVersionId").asText()).isEqualTo(""+seed.policy);
  assertThat(b.toString()).doesNotContain("access_token","certificate_id","canPublish","allowedActions");
 }
 @Test void realAuthorizationStateAndStrictQueries()throws Exception{
  f.call("GET",base,null,null,null).expect(401);
  for(String token:List.of(seed.sv,seed.admin,seed.pp,seed.pht))f.call("GET",base,null,token,null).expect(403);
  f.call("GET","/api/ctsv/mghp/dot-xet/"+seed.active+"/luu-tru",null,seed.cv,null).expect(409);
  for(String suffix:List.of("?extra=1","/ho-so?size=0","/ho-so?status=invalid","/ho-so?status=selected&status=rejected","/lich-su?category=invalid"))f.call("GET",base+suffix,null,seed.cv,null).expect(400);
  f.call("GET",base+"/ho-so/9223372036854775807",null,seed.cv,null).expect(404);
 }
 @Test void filtersPagingAndCountUseSameHistoricalMembership()throws Exception{
  var selected=f.call("GET",base+"/ho-so?status=selected&size=1",null,seed.cv,null).expect(200).body();
  assertThat(selected.path("totalElements").asInt()).isEqualTo(1);assertThat(selected.path("items").get(0).path("id").asText()).isEqualTo(""+app);
  var rejected=f.call("GET",base+"/ho-so?status=rejected_online&policyCode=M2",null,seed.cv,null).expect(200).body();assertThat(rejected.path("totalElements").asInt()).isEqualTo(1);
  assertThat(f.call("GET",base+"/ho-so?q=does-not-match",null,seed.cv,null).expect(200).body().path("totalElements").asInt()).isZero();
  var next=f.call("GET",base+"/ho-so?page=1&size=1",null,seed.cv,null).expect(200).body();assertThat(next.path("items").size()).isEqualTo(1);assertThat(next.path("totalElements").asInt()).isEqualTo(2);
 }
 @Test void archiveNeverFollowsNewSubmissionInAnotherRound()throws Exception{
  long original=jdbc.queryForObject("SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Long.class,app);
  long target=seed.round("draft","ARCHIVE-NEXT-"+UUID.randomUUID());
  jdbc.update("""
   INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,ten_khoa_luc_nop,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
   SELECT ho_so_id,2,nguoi_nop_id,SYSUTCDATETIME(),N'initial',?,phien_ban_chinh_sach_ke_khai_id,NEWID(),N'OTHER ROUND NAME',so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,N'OTHER ROUND FACULTY',dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE id=?
   """,target,original);
  var b=f.call("GET",base+"/ho-so/"+app,null,seed.cv,null).expect(200).body();assertThat(b.path("sourceSubmissionId").asText()).isEqualTo(""+original);
  assertThat(b.path("submittedVersions").size()).isEqualTo(1);assertThat(b.toString()).doesNotContain("OTHER ROUND NAME","OTHER ROUND FACULTY");
 }
 @Test void historyIsReadOnlyAndDoesNotInventActualOrActor()throws Exception{
  long before=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac",Long.class);
  var b=f.call("GET",base+"/lich-su?size=100",null,seed.cv,null).expect(200).body();
  assertThat(b.path("items").size()).isPositive();
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac",Long.class)).isEqualTo(before);
  assertThat(b.toString()).doesNotContain("CA_DUT_TOKEN","certificateId");
 }
 @Test void nullVersionDispositionHistoryStaysBoundToTheOldRound()throws Exception{
  for(String state:List.of("approved","rejected","withdrawn")){
   long round=seed.round("draft","ARC-NULL-EVENT-"+UUID.randomUUID());jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,seed.policy);long id=seed.application(round,state,seed.svId,1);
   String action=state.equals("approved")?"approve_application":state.equals("rejected")?"reject_application":"withdraw";
   jdbc.update("INSERT dbo.mghp_nhat_ky_ho_so(ho_so_id,nguoi_thao_tac_id,loai_chu_the_thao_tac,hanh_dong,trang_thai_moi,ly_do,thoi_diem_tao) VALUES(?,?,N'user',?,?,N'OLD ROUND REASON',SYSUTCDATETIME())",id,seed.cvId,action,state);
   jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",round);
   long original=jdbc.queryForObject("SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Long.class,id),next=seed.round("draft","ARC-NEXT-"+UUID.randomUUID());
   jdbc.update("""
    INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
    SELECT ho_so_id,2,nguoi_nop_id,SYSUTCDATETIME(),N'initial',?,phien_ban_chinh_sach_ke_khai_id,NEWID(),N'NEXT ROUND',so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE id=?
    """,next,original);
   var result=f.call("GET","/api/ctsv/mghp/dot-xet/"+round+"/luu-tru/ho-so/"+id,null,seed.cv,null).expect(200).body();
   assertThat(result.path("archiveStatus").asText()).isEqualTo(state.equals("approved")?"approved_online":state.equals("rejected")?"rejected_online":"withdrawn");
   assertThat(result.path("history").findValuesAsText("action")).contains(action);assertThat(result.toString()).contains("OLD ROUND REASON").doesNotContain("NEXT ROUND");
  }
 }
 @Test void everyStoredPdfStageAndOldVersionRemainAccessibleWithoutCallingProviderOnRead()throws Exception{
  var p=new PublicationHttpIT();p.port=port;p.jdbc=jdbc;p.files=files;p.signing=signing;p.provider=provider;p.manager=manager;p.portal=portal;
  try{p.setup();var b=p.bundle(false);long round=jdbc.queryForObject("SELECT q.dot_xet_id FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id WHERE v.id=?",Long.class,b.doc().version());
   String old=p.f.document(b.doc(),true),current=p.f.document(b.doc(),true);
   for(boolean minutes:List.of(true,false)){String doc=minutes?current:p.f.document(b.doc(),false);var prepared=p.f.prepare(doc);String path="/api/ctsv/yeu-cau-ky/"+prepared.body().path("id").asText();p.f.runStep(path,minutes?p.f.cv:p.f.pp,!minutes);p.f.runStep(path,p.f.pht,false);}
   long legacy=p.f.id("INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_tao_id,thoi_diem_tao) SELECT van_ban_id,3,N'ARCHIVE legacy thiếu PDF',NULL,ma_tham_chieu_nghiep_vu,lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,N'locked',nguoi_tao_id,thoi_diem_tao FROM dbo.phien_ban_van_ban WHERE id=?",Long.parseLong(old));
   jdbc.update("INSERT dbo.mghp_lien_ket_phien_ban_van_ban(loai_van_ban,bien_ban_id,phien_ban_van_ban_dung_chung_id,trang_thai,thoi_diem_tao) VALUES(N'bien_ban',?,?,N'superseded',SYSUTCDATETIME())",b.doc().minutes(),legacy);
   p.seal(b);var ctx=p.f.call("GET",b.path(),null,p.f.cv,null).expect(200);p.f.call("POST",b.path(),Map.of("code",ctx.body().path("code").asText(),"publicNote","ARCHIVE SYNTHETIC"),p.f.cv,ctx.tag()).expect(201);portal.tick();
   int calls=((SigningHttpIT.ProviderStub)provider).signs;var body=p.f.call("GET","/api/ctsv/mghp/dot-xet/"+round+"/luu-tru",null,p.f.cv,null).expect(200).body();
   assertThat(body.path("documents").size()).isEqualTo(4);assertThat(body.path("results").size()).isEqualTo(1);assertThat(body.path("round").path("completedAt").isTextual()).isTrue();
   var snapshots=new HashSet<String>();for(var doc:body.path("documents")){if(doc.path("id").asLong()==legacy){assertThat(doc.path("originalFile").isNull()).isTrue();continue;}snapshots.add(doc.path("originalFile").path("id").asText());if(doc.path("id").asText().equals(old)){assertThat(doc.path("linkStatus").asText()).isEqualTo("superseded");assertThat(doc.path("steps").size()).isZero();}else {assertThat(doc.path("steps").size()).isEqualTo(2);for(var step:doc.path("steps"))snapshots.add(step.path("outputFile").path("id").asText());}}
   assertThat(snapshots).hasSize(7);assertThat(((SigningHttpIT.ProviderStub)provider).signs).isEqualTo(calls);
  }finally{p.close();}
 }
 @Test void completedGuardDoesNotBlockAnUnrelatedReceivingRound()throws Exception{
  var closed=f.call("GET","/api/ctsv/mghp/ho-so/"+app,null,seed.cv,null).expect(200);
  f.call("POST","/api/ctsv/mghp/ho-so/"+app+"/ket-luan",Map.of("result","rejected","reason","ARCHIVE guard test"),seed.cv,closed.tag()).expect(409);
  var row=jdbc.queryForMap("SELECT trang_thai state FROM dbo.mghp_ho_so WHERE id=?",app);assertThat(row.get("state")).isEqualTo("approved");
  var activeApp=jdbc.queryForObject("SELECT id FROM dbo.mghp_ho_so WHERE dot_xet_id=?",Long.class,seed.active);
  var live=f.call("GET","/api/ctsv/mghp/ho-so/"+activeApp,null,seed.cv,null).expect(200);
  f.call("POST","/api/ctsv/mghp/ho-so/"+activeApp+"/ket-luan",Map.of("result","rejected","reason","ARCHIVE independent receiving round"),seed.cv,live.tag()).expect(200);
 }
 @Test void readWaitsForWholeCompletionCommitRatherThanCombiningUncommittedState()throws Exception{
  long target=seed.round("draft","ARC-CONCURRENT-"+UUID.randomUUID());
  var started=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var reading=new java.util.concurrent.CountDownLatch(1);var writerSession=new java.util.concurrent.atomic.AtomicInteger();
  try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
   var writer=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(manager).execute(s->{writerSession.set(jdbc.queryForObject("SELECT @@SPID",Integer.class));jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",target);started.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("read did not start");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return true;}));
   assertThat(started.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();var reader=pool.submit(()->{reading.countDown();return f.call("GET","/api/ctsv/mghp/dot-xet/"+target+"/luu-tru",null,seed.cv,null);});assertThat(reading.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
   boolean blocked=false;long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);while(System.nanoTime()<deadline){if(jdbc.queryForObject("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id=?",Integer.class,writerSession.get())>0){blocked=true;break;}Thread.sleep(20);}assertThat(blocked).as("SQL reader observed blocked behind uncommitted completion writer").isTrue();
   release.countDown();writer.get(15,java.util.concurrent.TimeUnit.SECONDS);var body=reader.get(20,java.util.concurrent.TimeUnit.SECONDS).expect(200).body();assertThat(body.path("round").path("status").asText()).isEqualTo("completed");assertThat(body.path("totals").path("applicationCount").asInt()).isZero();
  }finally{release.countDown();}
 }
}
