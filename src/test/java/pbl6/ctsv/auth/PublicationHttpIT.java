package pbl6.ctsv.auth;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import pbl6.ctsv.mghp.application.*;
import pbl6.ctsv.mghp.service.publication.PublicationWorker;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import pbl6.ctsv.mghp.service.signing.SigningWorker;
import static org.assertj.core.api.Assertions.*;


import java.util.concurrent.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
/** REAL HTTPS/JWT/JPA/SQL/crypto. CA and private storage are explicit P11 test doubles. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=SigningHttpIT.Config.class,
 properties={"ctsv.auth.enabled=true","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","ctsv.mghp.applications.enabled=true","ctsv.files.enabled=true","ctsv.files.reconciliation.enabled=false","ctsv.mghp.signing.enabled=true","ctsv.mghp.signing.worker.enabled=false","ctsv.mghp.publication.worker.enabled=false","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="publication.test.enabled",matches="true")
class PublicationHttpIT {
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;@Autowired pbl6.ctsv.shared.files.ManagedFiles files;
 @Autowired SigningWorker signing;@Autowired SigningProvider provider;@Autowired PublicationWorker portal;
 @Autowired pbl6.ctsv.shared.files.PrivateFileStorage storage;
 @Autowired org.springframework.context.ApplicationContext app;@Autowired org.springframework.transaction.PlatformTransactionManager manager;
 SigningHttpIT f;String otherStudent;long student,policy,ethnic,unit,cohort,cls;
 @BeforeAll void setup()throws Exception{
  f=new SigningHttpIT();f.port=port;f.jdbc=jdbc;f.files=files;f.worker=signing;f.provider=provider;f.setup();student=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.sinh_vien ORDER BY id DESC",Long.class);
  otherStudent=f.identity("sv")[1];
  long parent=jdbc.queryForObject("SELECT id FROM dbo.mghp_chinh_sach WHERE ma=N'M2'",Long.class);int rev=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=?",Integer.class,parent);
  policy=f.id("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac) VALUES(?,?,N'P12 SYNTHETIC',0.5,N'hoc_phi_chuong_trinh_chinh','20260101',N'draft',N'da_doi_chieu_nguon')",parent,rev);jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=SYSUTCDATETIME() WHERE id=?",policy);
  String marker="P12-"+UUID.randomUUID();ethnic=f.id("INSERT dbo.dan_toc(ten) VALUES(N'P12 SYNTHETIC')");unit=f.id("INSERT dbo.don_vi(ma,ten) VALUES(?,N'P12 SYNTHETIC')",marker);cohort=f.id("INSERT dbo.khoa_hoc(ma) VALUES(?)",marker);cls=f.id("INSERT dbo.lop_sinh_hoat(ma,khoa_hoc_id,khoa_quan_ly_id) VALUES(?,?,?)",marker,cohort,unit);
 }
 @AfterAll void close(){if(f!=null)f.close();}
 record Bundle(SigningHttpIT.Bundle doc,long semester,long process,long line) {String path(){return "/api/ctsv/mghp/phien-ban-quyet-dinh/"+doc.version()+"/cong-bo";}}
 Bundle bundle(boolean signed,Long existingProcess,Long benefit)throws Exception{
  return bundle(signed,existingProcess,benefit,null);
 }
 Bundle bundle(boolean signed,Long existingProcess,Long benefit,Long existingSemester)throws Exception{
  return bundle(signed,existingProcess,benefit,existingSemester,true);
 }
 Bundle bundle(boolean signed,Long existingProcess,Long benefit,Long existingSemester,boolean metadata)throws Exception{
  return bundle(signed,existingProcess,benefit,existingSemester,metadata,1);
 }
 Bundle bundle(boolean signed,Long existingProcess,Long benefit,Long existingSemester,boolean metadata,int groups)throws Exception{
  String code="P12-"+UUID.randomUUID();long semester=existingSemester==null?f.id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc) VALUES(?,N'P12 SYNTHETIC','20260901','20270131')",code):existingSemester;
  long round=f.id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'P12 SYNTHETIC',?,N'draft')",code,semester);
  jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",round,policy);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'closed' WHERE id=?",round);
  long root=f.id("INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(?,?,N'initial',?)",round,code,f.cvId);
  long version=f.id("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,sha256_tap_du_lieu,sha256_nguon,so_dong,nguoi_tao_id,ma_qd_luc_chot,so_qd_luc_chot,ngay_qd_luc_chot) VALUES(?,1,N'draft',N'after_meeting',?,?,?,?,?,?,?)",root,"a".repeat(64),"b".repeat(64),groups,f.cvId,code,metadata?"123/P12-SYNTHETIC":null,metadata?java.sql.Date.valueOf("2026-11-26"):null);
  long minutesId=f.id("INSERT dbo.mghp_bien_ban(dot_xet_id,ma_bb,phien_ban_qd_nguon_id,sha256_ds_hop,nguoi_tao_id) VALUES(?,?,?,?,?)",round,code,version,"a".repeat(64),f.cvId);var b=new SigningHttpIT.Bundle(version,minutesId,null,null);
  long firstProcess=0,firstLine=0;
  for(int group=0;group<groups;group++){
  long process=existingProcess==null?f.id("INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,ma_qua_trinh_hoc) VALUES(?,?)",student,"P12-"+UUID.randomUUID()):existingProcess;
  long application=f.id("INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) SELECT ?,?,?,?,?,?,N'approved'",code+"-"+group,round,student,process,jdbc.queryForObject("SELECT chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Long.class,policy),policy);
  long svUser=jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?",Long.class,student);
  long submission=f.id("INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao) VALUES(?,1,?,SYSUTCDATETIME(),N'initial',?,?,NEWID(),N'P12 SYNTHETIC',N'000000000000','20050101',N'Đà Nẵng',N'NAM',?,?,N'P12-SYNTHETIC',?,?,N'SYNTHETIC',N'0900000000')",application,svUser,round,policy,ethnic,cls,cohort,unit);
  long evaluation=f.id("INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,phien_ban_ho_so_nguon_id,ho_so_nguon_id,so_phien_ban_danh_gia,ma_pham_vi,ket_qua) VALUES(?,?,?,?,?,?,1,N'hoc_phi_chuong_trinh_chinh',N'dat')",student,process,semester,policy,submission,application);
  long eligible=f.id("INSERT dbo.mghp_khoang_du_dieu_kien(danh_gia_dieu_kien_id,ngay_bat_dau,ngay_ket_thuc) VALUES(?,'20260901','20261031')",evaluation);
  long candidate=f.id("INSERT dbo.mghp_ung_vien_phien_ban_qd(phien_ban_qd_id,danh_gia_dieu_kien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,ty_le_giam_luc_chot,ngay_du_dieu_kien_tu,ngay_du_dieu_kien_den,trang_thai_lua_chon,khoang_du_dieu_kien_id) VALUES(?,?,?,?,N'hoc_phi_chuong_trinh_chinh',0.5,'20260901','20261031',N'fully_selected',?)",version,evaluation,process,semester,eligible);
  long line=f.id("INSERT dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,quyen_huong_nguon_id,phien_ban_ho_so_nguon_id,danh_gia_dieu_kien_id,ung_vien_id,ma_pham_vi,ty_le_giam,loai_thao_tac,mssv_luc_chot,ho_ten_luc_chot,ten_chinh_sach_luc_chot,ngay_huong_tu,ngay_huong_den,pham_vi_thoi_gian_huong) VALUES(?,?,?,?,?,?,?,?,?,N'hoc_phi_chuong_trinh_chinh',0.5,N'apply',N'P12-SYNTHETIC',N'Sinh viên P12 SYNTHETIC',N'Chính sách P12 SYNTHETIC','20260901','20261031',N'partial_semester')",b.version(),student,process,semester,policy,benefit,submission,evaluation,candidate);
  jdbc.update("INSERT dbo.mghp_khoang_huong(dong_qd_id,ung_vien_id,ngay_bat_dau,ngay_ket_thuc,ty_le_giam) VALUES(?,?,'20260901','20261031',0.5)",line,candidate);
  if(group==0){firstProcess=process;firstLine=line;}
  }
  jdbc.update("UPDATE dbo.mghp_phien_ban_qd SET trang_thai=N'locked',thoi_diem_chot=SYSUTCDATETIME(),nguoi_chot_id=? WHERE id=?",f.cvId,b.version());
  if(signed){for(boolean minutes:List.of(true,false)){String doc=f.document(b,minutes);var prepared=f.prepare(doc);String path="/api/ctsv/yeu-cau-ky/"+prepared.body().path("id").asText();f.runStep(path,minutes?f.cv:f.pp,!minutes);f.runStep(path,f.pht,false);}}
  return new Bundle(b,semester,firstProcess,firstLine);
 }
 Bundle bundle(boolean signed)throws Exception{return bundle(signed,null,null);}
 SigningHttpIT.Reply context(Bundle b)throws Exception{var response=f.call("GET",b.path(),null,f.cv,null);if(response.status()==500)new org.springframework.transaction.support.TransactionTemplate(manager).execute(s->org.springframework.test.util.ReflectionTestUtils.invokeMethod(app.getBean("publicationReads"),"context",b.doc.version()));return response.expect(200);}
 Map<String,Object> command(Bundle b){return Map.of("code","MGHP-CB-"+b.doc.version(),"publicNote","Kết quả thử nghiệm P12 SYNTHETIC");}
 SigningHttpIT.Reply publish(Bundle b)throws Exception{return f.call("POST",b.path(),command(b),f.cv,context(b).tag());}
 long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM dbo."+table,Long.class);}
 @Test void unsignedAndPermissionsAndStrictRequests()throws Exception{
  var b=bundle(false);var c=context(b);assertThat(c.body().path("canPublish").asBoolean()).isFalse();assertThat(c.body().path("blockers").size()).isEqualTo(2);publish(b).expect(409);
  f.call("POST",b.path(),command(b),f.cv,null).expect(428);
  for(String token:List.of(f.sv,f.admin,f.pp,f.pht))f.call("GET",b.path(),null,token,null).expect(403);
  f.call("GET",b.path(),null,null,null).expect(401);f.call("GET",b.path()+"?unknown=1",null,f.cv,null).expect(400);
  f.call("GET","/api/ctsv/mghp/cong-bo/quyet-dinh?semesterId="+b.semester+"&roundId=9223372036854775807",null,f.cv,null).expect(400);
  f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp?studentId="+student,null,f.sv,null).expect(400);
  f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp",null,f.cv,null).expect(409);
 }
 @Test void publishesAtomicallyProjectsOwnWhitelistAndReplaysWithoutDuplicate()throws Exception{
  var b=bundle(true);assertThat(context(b).body().path("canPublish").asBoolean()).isTrue();long rights=count("mghp_quyen_huong"),jobs=count("cong_sv_su_kien_cap_nhat"),notices=count("thong_bao");
  f.call("POST",b.path(),command(b),f.cv,"\"stale\"").expect(412);
  publish(b).expect(201);publish(b).expect(200);assertThat(count("mghp_quyen_huong")).isEqualTo(rights+1);assertThat(count("cong_sv_su_kien_cap_nhat")).isEqualTo(jobs+1);assertThat(count("thong_bao")).isEqualTo(notices+1);
  assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("pending");
  f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp",null,f.sv,null).expect(503);
  portal.tick();assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("ready");
  jdbc.update("UPDATE dbo.hoc_ky SET nam_hoc_nguon=N'2026-2027' WHERE id=?",b.semester());
  var own=f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp",null,f.sv,null).expect(200);
  assertThat(own.body().get(0).path("year").asText()).isEqualTo("2026-2027");assertThat(own.body().get(0).path("roundId").asText()).isEqualTo(""+roundId(b));
  assertThat(jdbc.queryForObject("SELECT nam_hoc FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=(SELECT id FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?)",String.class,b.doc().version())).isNull();assertThat(own.body().toString()).contains("2026-10-31").doesNotContain("studentId","so_cccd","accounting","receipt","fileId");
  assertThat(f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp",null,otherStudent,null).expect(200).body().size()).isZero();
  long projected=count("cong_sv_ket_qua_mghp");portal.tick();assertThat(count("cong_sv_ket_qua_mghp")).isEqualTo(projected);
  f.call("POST",b.path(),Map.of("code",command(b).get("code"),"publicNote","Khác"),f.cv,context(b).tag()).expect(409);
  var result=f.call("GET","/api/ctsv/mghp/ket-qua-cong-bo?semesterId="+b.semester,null,f.cv,null).expect(200);assertThat(result.body().path("totalElements").asInt()).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_bien_dong_quyen_huong WHERE dong_qd_id=?",Long.class,b.line)).isEqualTo(1);
 }
 @Test void signedDecisionWithNullableNumberAndDateCanPublishPerContract()throws Exception{
  var b=bundle(true,null,null,null,false);
  assertThat(context(b).body().path("canPublish").asBoolean()).isTrue();
  publish(b).expect(201);portal.tick();
  var results=f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp?semester="+jdbc.queryForObject("SELECT ma FROM dbo.hoc_ky WHERE id=?",String.class,b.semester),null,f.sv,null).expect(200).body();
  assertThat(results.size()).isEqualTo(1);
  assertThat(results.get(0).path("decisionNumber").isNull()).isTrue();
  assertThat(results.get(0).path("decisionDate").isNull()).isTrue();
 }
 @Test void concurrentPublicationCreatesOneCommit()throws Exception{
  var b=bundle(true);String tag=context(b).tag();try(var pool=Executors.newFixedThreadPool(2)){var start=new CountDownLatch(1);Callable<Integer> call=()->{start.await();return f.call("POST",b.path(),command(b),f.cv,tag).status();};var a=pool.submit(call);var c=pool.submit(call);start.countDown();assertThat(List.of(a.get(),c.get())).containsExactlyInAnyOrder(201,200);}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?",Long.class,b.doc.version())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky WHERE dong_qd_id=?",Long.class,b.line)).isEqualTo(1);
 }
 @Test void failureAfterRightsBeforeOutboxRollsBackAllAndCanRetry()throws Exception{
  var b=bundle(true);String trigger="tr_p12_test_outbox_"+b.doc.version();long pubs=count("mghp_cong_bo"),rights=count("mghp_quyen_huong"),results=count("mghp_ket_qua_hoc_ky");
  jdbc.execute("CREATE TRIGGER dbo."+trigger+" ON dbo.cong_sv_su_kien_cap_nhat AFTER INSERT AS BEGIN THROW 51999,N'P12 injected failure',1; END");
  try{publish(b).expect(500);}finally{jdbc.execute("DROP TRIGGER dbo."+trigger);}
  assertThat(count("mghp_cong_bo")).isEqualTo(pubs);assertThat(count("mghp_quyen_huong")).isEqualTo(rights);assertThat(count("mghp_ket_qua_hoc_ky")).isEqualTo(results);publish(b).expect(201);
 }
 @Test void storageFailureDoesNotCommitPublication()throws Exception{
  var b=bundle(true);long pubs=count("mghp_cong_bo");var s=(SigningHttpIT.StorageStub)storage;s.failDownload=true;
  try{publish(b).expect(503);}finally{s.failDownload=false;}assertThat(count("mghp_cong_bo")).isEqualTo(pubs);publish(b).expect(201);
 }
 @Test void nextSemesterReusesBenefitAndPreservesPublishedHistory()throws Exception{
  var first=bundle(true);publish(first).expect(201);long benefit=jdbc.queryForObject("SELECT quyen_huong_id FROM dbo.mghp_ket_qua_hoc_ky WHERE dong_qd_id=?",Long.class,first.line);
  var next=bundle(true,first.process,benefit);long rights=count("mghp_quyen_huong");publish(next).expect(201);assertThat(count("mghp_quyen_huong")).isEqualTo(rights);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_bien_dong_quyen_huong WHERE quyen_huong_id=?",Long.class,benefit)).isEqualTo(2);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky WHERE quyen_huong_id=?",Long.class,benefit)).isEqualTo(2);portal.tick();assertThat(context(first).body().path("portalStatus").asText()).isEqualTo("ready");assertThat(context(next).body().path("portalStatus").asText()).isEqualTo("ready");
 }
 @Test void workerFaultRollsBackProjectionAndKeepsPublicationThenResumes()throws Exception{
  var b=bundle(true);publish(b).expect(201);long job=jdbc.queryForObject("SELECT id FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=(SELECT id FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?)",Long.class,b.doc.version());
  String trigger="tr_p12_test_projection_"+job;jdbc.execute("CREATE TRIGGER dbo."+trigger+" ON dbo.cong_sv_ket_qua_mghp AFTER INSERT AS BEGIN THROW 51999,N'P12 projection fault',1; END");
  try{portal.process(job);}finally{jdbc.execute("DROP TRIGGER dbo."+trigger);}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE su_kien_cap_nhat_id=?",Long.class,job)).isZero();assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("error");
  portal.process(job);portal.process(job);assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("ready");assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE su_kien_cap_nhat_id=?",Long.class,job)).isEqualTo(1);
 }
 @Test void knownInvalidBundleCannotPublishEvenWithAllSignatures()throws Exception{
  var b=bundle(true);jdbc.update("UPDATE dbo.mghp_phien_ban_qd SET ly_do_chan_cong_bo=N'P12 SYNTHETIC known invalid bundle' WHERE id=?",b.doc.version());assertThat(context(b).body().path("canPublish").asBoolean()).isFalse();publish(b).expect(409);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?",Long.class,b.doc.version())).isZero();
 }
 @Test void migrationRequiresCompleteEvidenceAndKeepsPublicationAppendOnly()throws Exception{
  // Assert the P12 milestones, not a global maximum that changes when another module adds a migration.
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND ((version='35' AND script=N'V35__mghp_publication_evidence.sql') OR (version='36' AND script=N'V36__mghp_round_publication_completion.sql'))",Integer.class)).isEqualTo(2);
  var b=bundle(false);long file=files.store(UUID.randomUUID(),f.cvId,f.pdf,"P12 constraint.pdf").id();
  assertThatThrownBy(()->jdbc.update("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,tep_bb_da_ky_id,tep_qd_da_ky_id,sha256_pdf_bb) VALUES(?,?,?,?,?)",b.doc.version(),"P12-bad-"+UUID.randomUUID(),file,file,"a".repeat(64))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  long pub=f.id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo) VALUES(?,?)",b.doc.version(),"P12-legacy-"+UUID.randomUUID());
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_cong_bo SET tep_bb_da_ky_id=?,tep_qd_da_ky_id=?,sha256_pdf_bb=?,sha256_pdf_qd=? WHERE id=?",file,file,"a".repeat(64),"b".repeat(64),pub)).isInstanceOf(org.springframework.dao.DataAccessException.class);
  assertThatThrownBy(()->jdbc.update("DELETE dbo.mghp_cong_bo WHERE id=?",pub)).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void delayedOldProjectionNeverDowngradesTheCurrentRevision()throws Exception{
  var b=bundle(true);publish(b).expect(201);long oldResult=jdbc.queryForObject("SELECT id FROM dbo.mghp_ket_qua_hoc_ky WHERE dong_qd_id=?",Long.class,b.line),oldJob=jdbc.queryForObject("SELECT id FROM dbo.cong_sv_su_kien_cap_nhat WHERE ket_qua_hoc_ky_nguon_id=?",Long.class,oldResult);
  // Consumer legacy/rebuild fixture only. No adjustment producer or business API is introduced.
  jdbc.update("UPDATE dbo.mghp_ket_qua_hoc_ky SET la_ban_hien_hanh=0 WHERE id=?",oldResult);
  long benefit=jdbc.queryForObject("SELECT quyen_huong_id FROM dbo.mghp_ket_qua_hoc_ky WHERE id=?",Long.class,oldResult);var revised=bundle(false,b.process,benefit,b.semester);
  long newPub=f.id("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,sha256_tap_du_lieu,thoi_diem_cong_bo) VALUES(?,?,?,SYSUTCDATETIME())",revised.doc.version(),"P12-legacy-revision-"+UUID.randomUUID(),"a".repeat(64));
  long newer=f.id("INSERT dbo.mghp_ket_qua_hoc_ky(ma_ket_qua_huong,lan_sua_doi,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,phien_ban_chinh_sach_id,dong_qd_id,quyen_huong_id,danh_gia_dieu_kien_id,loai_huong,loai_thao_tac,ty_le_giam,la_ban_hien_hanh,trang_thai,ngay_hieu_luc,trang_thai_ke_toan,thoi_diem_tao,ngay_huong_tu,ngay_huong_den,pham_vi_thoi_gian_huong) SELECT ma_ket_qua_huong,2,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,phien_ban_chinh_sach_id,?,quyen_huong_id,danh_gia_dieu_kien_id,loai_huong,loai_thao_tac,ty_le_giam,1,trang_thai,ngay_hieu_luc,trang_thai_ke_toan,thoi_diem_tao,ngay_huong_tu,ngay_huong_den,pham_vi_thoi_gian_huong FROM dbo.mghp_ket_qua_hoc_ky WHERE id=?",revised.line,oldResult);
  long newJob=f.id("INSERT dbo.cong_sv_su_kien_cap_nhat(he_thong_nguon,su_kien_id,cong_bo_id,loai_doi_tuong,ma_doi_tuong,lan_sua_doi_nguon,sha256_du_lieu_gui,ket_qua_hoc_ky_nguon_id,phien_ban_bo_chieu,trang_thai,so_lan_thu,thoi_diem_tiep_nhan) SELECT he_thong_nguon,NEWID(),?,loai_doi_tuong,ma_doi_tuong,2,sha256_du_lieu_gui,?,phien_ban_bo_chieu,N'pending',0,SYSUTCDATETIME() FROM dbo.cong_sv_su_kien_cap_nhat WHERE id=?",newPub,newer,oldJob);
  portal.process(newJob);portal.process(oldJob);portal.process(oldJob);
  assertThat(jdbc.queryForObject("SELECT ket_qua_hoc_ky_id FROM dbo.cong_sv_ket_qua_mghp WHERE la_ban_hien_hanh=1 AND ket_qua_hoc_ky_id IN(?,?)",Long.class,oldResult,newer)).isEqualTo(newer);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE ket_qua_hoc_ky_id IN(?,?)",Long.class,oldResult,newer)).isEqualTo(2);
 }
 @Test void previousGrantedPeriodDoesNotHideAnUnverifiedReviewRoot()throws Exception{
  var b=bundle(true);publish(b).expect(201);long benefit=jdbc.queryForObject("SELECT quyen_huong_id FROM dbo.mghp_ket_qua_hoc_ky WHERE dong_qd_id=?",Long.class,b.line);
  long next=f.id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc) VALUES(?,N'P12 kỳ sau thực tế','20270201','20270630',N'verified')","P12-NEXT-"+UUID.randomUUID());
  var ids=new ArrayList<String>();for(int page=0;;page++){var response=f.call("GET","/api/ctsv/mghp/quyen-huong/can-ra-soat?semesterId="+next+"&page="+page+"&size=100",null,f.cv,null).expect(200).body();ids.addAll(response.path("items").findValuesAsText("id"));if((page+1L)*100>=response.path("totalElements").asLong())break;}
  assertThat(ids).contains(""+benefit);
  assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(10),ngay_cong_nhan_den,23) FROM dbo.mghp_quyen_huong WHERE id=?",String.class,benefit)).isEqualTo("2026-10-31");
 }
 @Test void portalProfileRefreshesFromAuthoritativeStudentData()throws Exception{
  portal.tick();String name="P12 SYNTHETIC đổi tên "+UUID.randomUUID();jdbc.update("UPDATE dbo.sinh_vien SET ho_ten=?,lop_hien_tai_id=? WHERE id=?",name,cls,student);portal.tick();
  var profile=f.call("GET","/api/cong-sinh-vien/toi/thong-tin",null,f.sv,null).expect(200).body();assertThat(profile.path("fullName").asText()).isEqualTo(name);assertThat(profile.path("classCode").asText()).startsWith("P12-");
 }
 @Test void originalPdfSignatureIsPreservedAlongsideBothWorkflowSigners()throws Exception{
  byte[] original=f.pdf;try{f.pdf=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(original,300);var b=bundle(true);publish(b).expect(201);}finally{f.pdf=original;}
 }
 long roundId(Bundle b){return jdbc.queryForObject("SELECT dot_xet_id FROM dbo.mghp_quyet_dinh WHERE id=(SELECT quyet_dinh_id FROM dbo.mghp_phien_ban_qd WHERE id=?)",Long.class,b.doc.version());}
 Bundle sealedBundle()throws Exception{var b=bundle(true);seal(b);return b;}
 void seal(Bundle b){jdbc.update("UPDATE dbo.mghp_dot_xet SET thoi_diem_dong_xet=SYSUTCDATETIME(),nguoi_dong_xet_id=?,sha256_nguon_dong_xet=? WHERE id=?",f.cvId,"b".repeat(64),roundId(b));}
 String roundState(Bundle b){return jdbc.queryForObject("SELECT trang_thai FROM dbo.mghp_dot_xet WHERE id=?",String.class,roundId(b));}
 long job(Bundle b){return jdbc.queryForObject("SELECT id FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=(SELECT id FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?)",Long.class,b.doc.version());}
 @Test void completesRoundOnlyAfterPortalAndKeepsCompletedReadsAndWritesSafe()throws Exception{
  var b=sealedBundle();publish(b).expect(201);assertThat(roundState(b)).isEqualTo("closed");
  portal.process(job(b));assertThat(roundState(b)).isEqualTo("completed");
  var c=context(b);assertThat(c.body().path("round").path("status").asText()).isEqualTo("completed");
  assertThat(c.body().path("round").path("completedAt").isTextual()).isTrue();
  assertThat(c.body().path("round").path("completionPublicationId").asText()).isEqualTo(c.body().path("publication").path("id").asText());
  assertThat(c.body().path("accountingHandoff").asText()).isEqualTo("deferred_by_owner");
  String path="/api/ctsv/mghp/dot-xet/"+roundId(b);var r=f.call("GET",path,null,f.cv,null).expect(200);
  f.call("POST",path+"/gia-han-nhan-ho-so",Map.of("submissionDeadline","2027-01-01T00:00:00Z","reason","SYNTHETIC completed must reject"),f.cv,r.tag()).expect(409);
  f.call("GET","/api/cong-sinh-vien/toi/ket-qua-mghp",null,f.sv,null).expect(200);
  f.call("GET","/api/ctsv/mghp/quyet-dinh/"+c.body().path("decision").path("decisionId").asText()+"/lich-su",null,f.cv,null).expect(200);
  long pdf=c.body().path("documents").get(0).path("file").path("id").asLong();
  var pdfResponse=f.http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://127.0.0.1:"+port+"/api/ctsv/tep/"+pdf+"/noi-dung")).header("Authorization","Bearer "+f.cv).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());
  assertThat(pdfResponse.statusCode()).isEqualTo(200);assertThat(pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(pdfResponse.body())).isEqualTo(c.body().path("documents").get(0).path("file").path("sha256").asText());
  publish(b).expect(200);portal.process(job(b));portal.tick();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'ROUND_COMPLETE' AND loai_doi_tuong=N'mghp_dot_xet' AND doi_tuong_id=?",Long.class,""+roundId(b))).isEqualTo(1);
 }
 @Test void processedPublicationIsReconciledAfterMissingReviewClosureIsResolved()throws Exception{
  var b=bundle(true);publish(b).expect(201);portal.process(job(b));assertThat(roundState(b)).isEqualTo("closed");
  String path="/api/ctsv/mghp/dot-xet/"+roundId(b);var r=f.call("GET",path,null,f.cv,null).expect(200);
  f.call("POST",path+"/hoan-tat",Map.of("reason","SYNTHETIC must not bypass missing review closure"),f.cv,r.tag()).expect(409);
  seal(b);portal.tick();assertThat(roundState(b)).isEqualTo("completed");
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.cong_sv_su_kien_cap_nhat WHERE id=?",String.class,job(b))).isEqualTo("processed");
 }
 @Test void completionAuditFailureRollsBackLastProjectionAndCanResumeWithoutRepublishing()throws Exception{
  var b=sealedBundle();publish(b).expect(201);long job=job(b);String trigger="tr_p12_complete_audit_"+job;
  jdbc.execute("CREATE TRIGGER dbo."+trigger+" ON dbo.nhat_ky_thao_tac AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE hanh_dong=N'ROUND_COMPLETE' AND doi_tuong_id=N'"+roundId(b)+"') THROW 51999,N'P12 completion audit fault',1; END");
  try{portal.process(job);}finally{jdbc.execute("DROP TRIGGER dbo."+trigger);}
  assertThat(roundState(b)).isEqualTo("closed");assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("error");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE su_kien_cap_nhat_id=?",Long.class,job)).isZero();
  portal.process(job);assertThat(roundState(b)).isEqualTo("completed");publish(b).expect(200);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?",Long.class,b.doc.version())).isEqualTo(1);
 }
 @Test void concurrentCompletionIsOnceAndMetadataCannotBeChanged()throws Exception{
  var b=sealedBundle();publish(b).expect(201);long job=job(b);
  try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var tasks=new ArrayList<Future<?>>();for(int i=0;i<2;i++)tasks.add(pool.submit(()->{gate.await();portal.process(job);return null;}));gate.countDown();for(var t:tasks)t.get();}
  assertThat(roundState(b)).isEqualTo("completed");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'ROUND_COMPLETE' AND doi_tuong_id=?",Long.class,""+roundId(b))).isEqualTo(1);
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_dot_xet SET thoi_diem_hoan_tat=DATEADD(second,1,thoi_diem_hoan_tat) WHERE id=?",roundId(b))).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void timelineReadsActualSigningPublicationAndCompletionWithoutInventedDates()throws Exception{
  var b=sealedBundle();publish(b).expect(201);portal.process(job(b));
  var progress=f.call("GET","/api/ctsv/mghp/dot-xet/"+roundId(b)+"/tien-do",null,f.cv,null).expect(200).body().path("stages");
  for(String code:List.of("signing","publication","completion")){var stage=java.util.stream.StreamSupport.stream(progress.spliterator(),false).filter(s->code.equals(s.path("code").asText())).findFirst().orElseThrow();assertThat(stage.path("status").asText()).isEqualTo("completed");assertThat(stage.path("actualTime").isTextual()).isTrue();}
  var legacy=bundle(false);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",roundId(legacy));
  var detail=f.call("GET","/api/ctsv/mghp/dot-xet/"+roundId(legacy),null,f.cv,null).expect(200).body();assertThat(detail.path("completedAt").isNull()).isTrue();
 }
 @Test void actualPortalCompletionReleasesTheGlobalNextRoundOpenGuard()throws Exception{
  var b=sealedBundle();
  // Isolate only synthetic fixtures in this owner/marker-guarded test DB; restore them below.
  // This precondition is never executed on DEV and does not simulate completion of the round under test.
  var prior=jdbc.queryForList("SELECT id,trang_thai FROM dbo.mghp_dot_xet WHERE id<>? AND trang_thai IN(N'open',N'closed') AND cong_bo_hoan_tat_id IS NULL",roundId(b));
  for(var row:prior)jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",row.get("id"));
  try{
   long term=f.id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'P12 completion next term','20270201','20270630',N'verified',N'SYNTHETIC source')","P12-COMPLETE-"+UUID.randomUUID());
   var now=app.getBean(java.time.Clock.class).instant();var body=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("code","P12-NEXT-"+UUID.randomUUID()).put("semesterId",""+term).put("name","P12 SYNTHETIC next round").putNull("description").put("opensAt",now.plusSeconds(3600).toString()).put("submissionDeadline",now.plusSeconds(86400).toString()).put("reviewDeadline",now.plusSeconds(172800).toString()).put("allowRetroactive",true).put("retroactiveMode","theo_phap_luat").put("midSemesterMode","khoang_ngay_chuyen_vien_xac_nhan");
   body.putArray("policyVersions").addObject().put("policyVersionId",""+policy).putNull("applicationTemplateFileId").put("order",1);
   String path="/api/ctsv/mghp/dot-xet/"+f.call("POST","/api/ctsv/mghp/dot-xet",body,f.cv,null).expect(201).body().path("id").asText();
   var next=f.call("GET",path,null,f.cv,null).expect(200);publish(b).expect(201);
   var denied=f.call("POST",path+"/mo",null,f.cv,next.tag()).expect(409);assertThat(denied.body().path("code").asText()).isEqualTo("ROUND_PREVIOUS_NOT_COMPLETED");
   try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var worker=pool.submit(()->{gate.await();portal.process(job(b));return null;});var open=pool.submit(()->{gate.await();return f.call("POST",path+"/mo",null,f.cv,next.tag());});gate.countDown();worker.get();var response=open.get();assertThat(response.status()).isIn(200,409);if(response.status()==409)assertThat(response.body().path("code").asText()).isEqualTo("ROUND_PREVIOUS_NOT_COMPLETED");}
   assertThat(roundState(b)).isEqualTo("completed");
   var currentNext=f.call("GET",path,null,f.cv,null).expect(200);
   f.call("POST",path+"/mo",null,f.cv,currentNext.tag()).expect(200);
  }finally{for(var row:prior)jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=? WHERE id=? AND cong_bo_hoan_tat_id IS NULL",row.get("trang_thai"),row.get("id"));}
 }
 @Test void entirePortalSetIsRequiredBeforeCompletingTwoGroups()throws Exception{
  var b=bundle(true,null,null,null,true,2);seal(b);publish(b).expect(201);
  var jobs=jdbc.queryForList("SELECT id FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=(SELECT id FROM dbo.mghp_cong_bo WHERE phien_ban_qd_id=?) ORDER BY id",Long.class,b.doc.version());assertThat(jobs).hasSize(2);
  portal.process(jobs.getFirst());assertThat(roundState(b)).isEqualTo("closed");
  // Fault fixture: a processed marker without its projection is not evidence that the whole Portal is ready.
  jdbc.update("UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'processed' WHERE id=?",jobs.getLast());portal.tick();assertThat(roundState(b)).isEqualTo("closed");
  jdbc.update("UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'pending' WHERE id=?",jobs.getLast());portal.process(jobs.getLast());assertThat(roundState(b)).isEqualTo("completed");
 }
 @Test void academicYearRoundAndApplicationFiltersRunBeforePagination()throws Exception{
  var a=bundle(false);var b=bundle(false);var c=bundle(false);var year="YEAR-"+UUID.randomUUID();
  jdbc.update("UPDATE dbo.hoc_ky SET nam_hoc_nguon=? WHERE id IN(?,?)",year,a.semester(),b.semester());
  assertThat(f.call("GET","/api/ctsv/mghp/dot-xet?academicYear=__unassigned__&semesterId="+c.semester(),null,f.cv,null).expect(200).body().path("totalElements").asLong()).isEqualTo(1);
  assertThat(f.call("GET","/api/ctsv/mghp/ho-so?academicYear=__unassigned__&semesterId="+c.semester(),null,f.cv,null).expect(200).body().path("totalElements").asLong()).isEqualTo(1);
  String filter="academicYear="+java.net.URLEncoder.encode(year,java.nio.charset.StandardCharsets.UTF_8);
  var page=f.call("GET","/api/ctsv/mghp/dot-xet?"+filter+"&size=1",null,f.cv,null).expect(200).body();
  assertThat(page.path("totalElements").asLong()).isEqualTo(2);assertThat(page.path("items").size()).isEqualTo(1);
  var next=f.call("GET","/api/ctsv/mghp/dot-xet?"+filter+"&size=1&page=1",null,f.cv,null).expect(200).body();
  assertThat(next.path("items").get(0).path("id").asText()).isNotEqualTo(page.path("items").get(0).path("id").asText());
  assertThat(f.call("GET","/api/ctsv/mghp/dot-xet?"+filter+"&semesterId="+a.semester()+"&roundId="+roundId(b),null,f.cv,null).expect(200).body().path("totalElements").asLong()).isZero();
  assertThat(f.call("GET","/api/ctsv/mghp/ho-so?"+filter+"&size=1",null,f.cv,null).expect(200).body().path("totalElements").asLong()).isEqualTo(2);
  assertThat(f.call("GET","/api/ctsv/mghp/ho-so?"+filter+"&semesterId="+a.semester(),null,f.sv,null).expect(200).body().path("totalElements").asLong()).isEqualTo(1);
  f.call("GET","/api/ctsv/mghp/ho-so?"+filter+"&stage=hard-copy",null,f.cv,null).expect(200);
  assertThat(f.call("GET","/api/ctsv/mghp/ho-so?academicYear=missing-year",null,f.sv,null).expect(200).body().path("totalElements").asLong()).isZero();
  f.call("GET","/api/ctsv/mghp/dot-xet?academicYear=",null,f.cv,null).expect(400);
  f.call("GET","/api/ctsv/mghp/dot-xet?academicYear=a&academicYear=b",null,f.cv,null).expect(400);
 }
 @Test void roundFilterCatalogPreservesRoleScopesAndPaginates()throws Exception{
  var a=bundle(false);String doc=f.document(a.doc(),true);var request=f.prepare(doc);
  String year="SIGN-YEAR-"+UUID.randomUUID();jdbc.update("UPDATE dbo.hoc_ky SET nam_hoc_nguon=? WHERE id=?",year,a.semester());
  var scoped=f.call("GET","/api/ctsv/tai-lieu-ky?academicYear="+year+"&semesterId="+a.semester()+"&roundId="+roundId(a)+"&size=1",null,f.pht,null).expect(200).body();
  assertThat(scoped.path("totalElements").asLong()).isEqualTo(1);assertThat(scoped.path("items").get(0).path("id").asText()).isEqualTo(request.body().path("id").asText());
  assertThat(f.call("GET","/api/ctsv/tai-lieu-ky?academicYear=wrong-year",null,f.pht,null).expect(200).body().path("totalElements").asLong()).isZero();
  var cv=f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?size=1",null,f.cv,null).expect(200).body();
  assertThat(cv.path("items").size()).isEqualTo(1);assertThat(cv.path("items").get(0).has("academicYear")).isTrue();
  var noRequest=bundle(false);
  var managerOptions=f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=signing&size=100",null,f.cv,null).expect(200).body();
  assertThat(managerOptions.path("items").findValuesAsText("id")).contains(""+roundId(a)).doesNotContain(""+roundId(noRequest));
  var pht=f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=signing&size=100",null,f.pht,null).expect(200).body();
  assertThat(pht.path("items").findValuesAsText("id")).contains(""+roundId(a));
  f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet",null,f.pp,null).expect(403);
  f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=signing",null,f.admin,null).expect(403);
  f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=bad",null,f.cv,null).expect(400);
  f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet",null,null,null).expect(401);
  f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?scope=rounds&scope=signing",null,f.cv,null).expect(400);
  var student=f.call("GET","/api/ctsv/mghp/bo-loc-dot-xet?size=100",null,f.sv,null).expect(200).body();
  for(var item:student.path("items"))assertThat(item.path("status").asText()).isIn("open","closed","completed");
 }
 @Test void sourceHashMismatchDoesNotCompleteEvenWhenPortalIsApplied()throws Exception{
  var b=bundle(true);jdbc.update("UPDATE dbo.mghp_dot_xet SET thoi_diem_dong_xet=SYSUTCDATETIME(),nguoi_dong_xet_id=?,sha256_nguon_dong_xet=? WHERE id=?",f.cvId,"c".repeat(64),roundId(b));
  publish(b).expect(201);portal.process(job(b));assertThat(context(b).body().path("portalStatus").asText()).isEqualTo("ready");assertThat(roundState(b)).isEqualTo("closed");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'ROUND_COMPLETE' AND doi_tuong_id=?",Long.class,""+roundId(b))).isZero();
 }
}
