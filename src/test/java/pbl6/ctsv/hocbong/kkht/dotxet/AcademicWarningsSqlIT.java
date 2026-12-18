package pbl6.ctsv.hocbong.kkht.dotxet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
/** Real SQL/JPA/source/worker/publication, mocked Auth grant; every synthetic fixture rolls back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AcademicWarningsSqlIT {
 final HoanTatLanXetSqlIT h=new HoanTatLanXetSqlIT();
 @BeforeAll void setup()throws Exception{h.setup();}
 @AfterAll void close(){h.close();}
 HocBongSqlFixture db(){return h.db();}
 void saveFund(HsiDuLieuSqlIT.Fixture f){h.base.fund.save(f,h.base.fund.preview(f));}
 long run(HsiDuLieuSqlIT.Fixture f){long id=h.enqueue(f);h.worker.tinh(h.worker.nhan(id).orElseThrow());assertThat(h.base.repo.doc(id).getTrangThai()).isEqualTo("succeeded");return id;}
 @ParameterizedTest @ValueSource(strings={"NULL_CONDUCT","NULL_AVERAGE","DUPLICATE_ACADEMIC","NULL_PROGRAMME","ABSENT_STUDENT","HIGH_AVERAGE","LOW_AVERAGE","OVERFLOW_AVERAGE","HIGH_CONDUCT","LOW_CONDUCT"})
 void individualAnomalyBecomesNotAssessedAndKeepsExactEvidence(String kind){h.base.fixture(f->{
  h.eligible(f);
  switch(kind){
   case "NULL_CONDUCT"->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_ren_luyen_nguon=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
   case "NULL_AVERAGE"->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
   case "DUPLICATE_ACADEMIC"->db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon) VALUES(?,?,?,8,N'80')",f.a(),f.base().source(),f.group().a());
   case "NULL_PROGRAMME"->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET chuong_trinh_dao_tao_id=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
   case "ABSENT_STUDENT"->db().jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?",f.a());
   case "HIGH_AVERAGE","LOW_AVERAGE","OVERFLOW_AVERAGE"->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=? WHERE sinh_vien_id=? AND hoc_ky_id=?",new java.math.BigDecimal(kind.equals("HIGH_AVERAGE")?"11":kind.equals("LOW_AVERAGE")?"-1":"10000000000"),f.a(),f.base().source());
   case "HIGH_CONDUCT","LOW_CONDUCT"->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_ren_luyen_nguon=? WHERE sinh_vien_id=? AND hoc_ky_id=?",kind.equals("HIGH_CONDUCT")?"101":"-1",f.a(),f.base().source());
  }
  saveFund(f);long id=run(f);var page=h.read().danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,null,true);
  var row=page.items().stream().filter(r->r.studentId().equals(""+f.a())).findFirst().orElseThrow();assertThat(row.needsReview()).isTrue();assertThat(row.level()).isNull();assertThat(row.automaticAmount()).isNull();
  var detail=h.read().doc(f.round(),id,Long.parseLong(row.id()));assertThat(detail.conditions()).isEmpty();assertThat(detail.sourceBasis().path("academic").path("issues").isEmpty()).isFalse();
  assertThat(h.read().danhSach(f.round(),id,new int[]{0,20},"DAT",null,null,null,true).items()).isEmpty();
 });}
 @Test void studentWithoutAnyAcademicRecordIsIncludedFromCurrentProgramme(){h.base.fixture(f->{
  long student=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN Chưa có học vụ',?)","SYN-WARN-"+UUID.randomUUID(),f.group().a());
  assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE sinh_vien_id=?",Integer.class,student)).isZero();
  long id=run(f);var page=h.read().danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,null,true);assertThat(page.groups().getFirst().studentCount()).isEqualTo(3);
  var row=page.items().stream().filter(r->r.studentId().equals(""+student)).findFirst().orElseThrow();assertThat(row.reviewReasons()).contains("MISSING_ACADEMIC");
  var d=h.read().doc(f.round(),id,Long.parseLong(row.id()));assertThat(d.sourceBasis().path("academicId").isNull()).isTrue();assertThat(d.sourceBasis().path("academic").path("academicRows")).isEmpty();
 });}
 @ParameterizedTest @ValueSource(strings={"NO_ROWS","ALL_NULL","PARTIAL_PASS","PARTIAL_FAIL"})
 void incompleteCourseGradesWarnButStillClassifyAndRank(String kind){h.base.fixture(f->{
  h.eligible(f);
  if(kind.equals("NO_ROWS"))db().jdbc.update("DELETE dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  else{db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
   if(!kind.equals("ALL_NULL"))db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=? WHERE id=(SELECT MIN(id) FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?)",kind.equals("PARTIAL_FAIL")?4:8,f.a(),f.base().source());}
  long id=run(f);String status=kind.equals("PARTIAL_FAIL")?"KHONG_DAT":"DAT";var page=h.read().danhSach(f.round(),id,new int[]{0,20},status,null,null,null,true);
  assertThat(page.items()).singleElement().satisfies(r->{assertThat(r.studentId()).isEqualTo(""+f.a());assertThat(r.needsReview()).isTrue();assertThat(r.status()).isEqualTo(status);if(status.equals("DAT")){assertThat(r.level()).isEqualTo("A");assertThat(r.displayOrder()).isEqualTo(1);assertThat(r.automaticAmount()).isNotNull();}else assertThat(r.displayOrder()).isNull();});
  var detail=h.read().doc(f.round(),id,Long.parseLong(page.items().getFirst().id()));assertThat(detail.conditions()).anySatisfy(c->{assertThat(c.ma()).isEqualTo("COURSE_FINAL_GRADE_MIN");assertThat(c.ketQua()).isEqualTo(status.equals("DAT")?"CANH_BAO":"KHONG_DAT");});
 });}
 @Test void mismatchRetainsRawProgrammeWhileRoutingViaCurrentProfile(){h.base.fixture(f->{
  long outside=db().insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT khác',?,?,?,?, 'CN')","SYN-WARN-"+UUID.randomUUID(),f.group().national(),f.group().faculty(),"2089-01-01",f.base().source());
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET chuong_trinh_dao_tao_id=? WHERE sinh_vien_id=? AND hoc_ky_id=?",outside,f.a(),f.base().source());saveFund(f);
  long id=run(f);var page=h.read().danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,null,true);var r=page.items().stream().filter(v->v.studentId().equals(""+f.a())).findFirst().orElseThrow();assertThat(r.programmeId()).isEqualTo(""+f.group().b());assertThat(r.reviewReasons()).contains("MISMATCHED_PERIOD_PROGRAMME");
  assertThat(h.read().doc(f.round(),id,Long.parseLong(r.id())).sourceBasis().path("academic").path("academicRows").get(0).path("programmeId").asText()).isEqualTo(""+outside);
 });}
 @Test void unknownGraduationAndKnownInvalidCourseStillBlockForAssessableStudent(){h.base.fixture(f->{
  h.eligible(f);db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET du_dieu_kien_tot_nghiep=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());assertThatThrownBy(()->h.enqueue(f)).hasMessage("PREPARED_DATA_NOT_READY");assertThat(h.base.repo.dem(f.round())).isZero();
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET du_dieu_kien_tot_nghiep=1 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=11 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());assertThatThrownBy(()->h.enqueue(f)).hasMessage("PREPARED_DATA_NOT_READY");
 });}
 @Test void rawAcademicChangeAfterStagingCannotPublishAnOldWarning(){h.base.fixture(f->{
  h.eligible(f);db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_ren_luyen_nguon=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());long id=h.enqueue(f);var claim=h.stage(f,id);
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_ren_luyen_nguon=N'90' WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());assertThatThrownBy(()->h.full.hoanTat(id,claim.generation(),claim.owner())).hasMessage("PREPARED_DATA_CHANGED");assertThat(h.base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void duplicateAcademicsAcrossTwoGroupsDoNotInvalidateTheirSeparatelyConfirmedFunds(){h.base.fixture(f->{
  var groups=h.base.fund.hsi.groups;var configured=groups.configured;var g=f.group();var old=configured.doc(g.groupId());
  configured.sua(g.groupId(),new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Sua(List.of(g.a()),configured.nguon(g.cohort(),g.faculty(),null,g.groupId()).catalogRevision()),old.etag(),f.base().actor());
  var second=configured.tao(new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Tao("SYN Cảnh báo nhóm B",g.cohort(),g.faculty(),List.of(g.b()),f.base().source(),java.math.BigDecimal.ZERO,configured.nguon(g.cohort(),g.faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.base().actor());long groupB=Long.parseLong(second.view().body().id());
  var before=groups.writer.doc(f.round());groups.writer.capNhat(f.round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.Sua(groups.scope.khaDung(f.base().source(),f.round()).revision(),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Selection(List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Key(g.groupId(),2),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Key(groupB,1))),f.base().rule(),true,"KHONG_LOC"),before.etag(),f.base().actor());
  db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon) VALUES(?,?,?,8,N'80')",f.a(),f.base().source(),g.b());
  for(long group:List.of(g.groupId(),groupB)){String tag=groups.writer.doc(f.round()).etag();var preview=h.base.fund.service.xemTruoc(f.round(),g.cohort(),group,tag);h.base.fund.service.luu(f.round(),g.cohort(),group,tag,preview.fundEtag(),preview.previewRevision(),f.base().actor());}
  long id=run(f);var rows=h.read().danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,null,true);assertThat(rows.items()).anySatisfy(r->{assertThat(r.studentId()).isEqualTo(""+f.a());assertThat(r.reviewReasons()).contains("AMBIGUOUS_ACADEMIC");});assertThat(rows.groups()).hasSize(2);assertThat(rows.groups().stream().mapToInt(r->r.studentCount()).sum()).isEqualTo(2);
 });}
 @Test void full4HistoryStillUsesOriginalMissingMoneyLane(){h.base.fixture(f->{
  h.eligible(f);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  var legacy=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.OPTIONAL_TUITION_VERSION;}public void hoanTat(long id,long generation,UUID owner){h.full.hoanTat(id,generation,owner);}};
  var receiver=h.base.service(List.of(legacy),h.base.fund.wiring.getBean(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class));var context=receiver.nguCanh(f.round());long id=Long.parseLong(receiver.gui(f.round(),context.roundEtag(),new pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.Lenh(UUID.randomUUID(),context.contextRevision(),context.fundRevision()),f.base().actor(),h.base.principal).body().id());var worker=h.worker(List.of(legacy));worker.tinh(worker.nhan(id).orElseThrow());
  var rows=h.results.trang(id,h.base.repo.doc(id).getPublishedGeneration(),0);assertThat(rows).filteredOn(r->r.studentId()==f.a()).singleElement().satisfies(r->{assertThat(r.format()).isEqualTo(5);assertThat(r.amount()).isNull();assertThat(r.status()).isEqualTo("DAT");});assertThat(h.base.repo.doc(id).getPipelineVersion()).isEqualTo(HoanTatLanXetService.OPTIONAL_TUITION_VERSION);
 });}
}
