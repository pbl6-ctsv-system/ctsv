package pbl6.ctsv.hocbong.kkht.dotxet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.Lenh;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real output validator/publisher/SQL/proof. Accepted Auth identity/grant are test doubles; fixtures roll back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HoanTatLanXetSqlIT {
 final LanXetSqlIT base=new LanXetSqlIT();HoanTatLanXetService full;LanXetService service;ThucThiLanXet worker;KetQuaRepository results;
 HocBongSqlFixture db(){return base.db();}
 @BeforeAll void setup()throws Exception{base.setup();results=new KetQuaRepository(db().em,db().jdbc);full=publisher(base.fund.wiring.getBean(NhatKyHocBongWriter.class));service=base.service(List.of(full),base.fund.wiring.getBean(NhatKyHocBongWriter.class));worker=worker(List.of(full));}
 HoanTatLanXetService publisher(NhatKyHocBongWriter audit){return publisher(audit,db().authz);}
 HoanTatLanXetService publisher(NhatKyHocBongWriter audit,FoundationAuthzPort port){return new HoanTatLanXetService(db().context.getBean(PlatformTransactionManager.class),base.repo,results,db().context.getBean(DotXetRepository.class),base.fund.hsi.groups.writer,db().context.getBean(QuyTacApDungAccess.class),base.fund.service,base.auth,db().identities,port,base.fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,audit);}
 ThucThiLanXet worker(List<HoanTatQuyTrinh> pipelines){return worker(pipelines,base.repo);}
 ThucThiLanXet worker(List<HoanTatQuyTrinh> pipelines,LanXetRepository repo){return worker(pipelines,repo,db().authz);}
 ThucThiLanXet worker(List<HoanTatQuyTrinh> pipelines,LanXetRepository repo,FoundationAuthzPort port){return new ThucThiLanXet(db().context.getBean(PlatformTransactionManager.class),repo,db().context.getBean(DotXetRepository.class),base.fund.hsi.groups.writer,service,db().context.getBean(QuyTacApDungAccess.class),base.fund.service,base.auth,db().identities,port,base.fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,base.fund.wiring.getBean(NhatKyHocBongWriter.class),pipelines);}
 @AfterAll void close(){base.close();}
 @Test void HPKX_missingTuitionStillAssessedRankedAndSelectedWithUnknownMoney(){base.fixture(f->{
  eligible(f);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  base.fund.save(f,base.fund.preview(f));long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());
  var page=read().danhSach(f.round(),id,new int[]{0,20},"DAT",null,null,null);
  assertThat(page.items()).singleElement().satisfies(r->{assertThat(r.studentId()).isEqualTo(""+f.a());assertThat(r.level()).isEqualTo("A");assertThat(r.displayOrder()).isEqualTo(1);assertThat(r.automaticAmount()).isNull();});
  assertThat(page.groups().getFirst().studentCount()).isEqualTo(2);assertThat(page.groups().getFirst().totalAmount()).isNull();
  var selected=read().xemTruoc(f.round(),id,new pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon(page.resultHash(),"all",List.of()));
  assertThat(selected.selectedCount()).isEqualTo(1);assertThat(selected.totalAmount()).isNull();assertThat(selected.groups().getFirst().remaining()).isNull();
  var detail=read().doc(f.round(),id,Long.parseLong(page.items().getFirst().id()));assertThat(detail.sourceBasis().path("tuition").path("issues").toString()).contains("MISSING_TUITION");
 });}
 // Source paid is NOT NULL: HP-SYNC already normalizes NULL to0. Defensive NULL is tested at the public-port/unit boundary.
 @ParameterizedTest @CsvSource({"-2,NULL","-2,-1","-2,0","-2,10","0,NULL","0,-1","0,0","0,10","20,NULL","20,-1","20,0","20,10","20,-999999999999999999.9999999999"})
 void HPKX_paidDueMatrixKeepsEligibilitySignedFundAndUnknownAmount(String paid,String due){base.fixture(f->{
  eligible(f);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=?,hoc_phi=?,phien_ban_anh_xa=N'tuition-full-sum-21-to-20-1' WHERE sinh_vien_id=? AND hoc_ky_id=?",new java.math.BigDecimal(paid),due.equals("NULL")?null:new java.math.BigDecimal(due),f.a(),f.base().source());
  var preview=base.fund.preview(f);var expectedPaid=db().jdbc.queryForObject("SELECT SUM(hoc_phi_da_nop) FROM dbo.hoc_phi_sinh_vien_ky WHERE hoc_ky_id=? AND dang_hien_dien_nguon=1",java.math.BigDecimal.class,f.base().source());
  assertThat(new java.math.BigDecimal(preview.totalTuition())).isEqualByComparingTo(expectedPaid);base.fund.save(f,preview);
  long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());var rows=read().danhSach(f.round(),id,new int[]{0,20},"DAT",null,null,null);
  assertThat(rows.items()).singleElement().satisfies(r->{assertThat(r.studentId()).isEqualTo(""+f.a());assertThat(r.level()).isEqualTo("A");assertThat(r.displayOrder()).isEqualTo(1);assertThat(r.automaticAmount()).isEqualTo(due.equals("10")?"15":null);assertThat(r.tuition()).isEqualTo(paid.equals("NULL")?"0":paid);});
  assertThat(db().jdbc.queryForObject("SELECT dinh_dang_ket_qua FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",Integer.class,id,f.a())).isEqualTo(6);
 });}
 @Test void HPKX_rawDueNullToZeroChangeAfterStagingStillStalesWithSameContribution(){base.fixture(f->{
  eligible(f);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());base.fund.save(f,base.fund.preview(f));long id=enqueue(f);var c=stage(f,id);
  db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("PREPARED_DATA_CHANGED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @ParameterizedTest @ValueSource(strings={"KKHT-GROUPS-FULL-1","KKHT-GROUPS-FULL-2","KKHT-GROUPS-FULL-3"})
 void HPKX_acceptedLegacyVersionsKeepTheirOriginalAmountAndManifest(String version){base.fixture(f->{
  eligible(f);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  var legacy=new HoanTatQuyTrinh(){public String phienBan(){return version;}public void hoanTat(long run,long generation,UUID owner){full.hoanTat(run,generation,owner);}};
  var receiver=base.service(List.of(legacy),base.fund.wiring.getBean(NhatKyHocBongWriter.class));var context=receiver.nguCanh(f.round());
  long id=Long.parseLong(receiver.gui(f.round(),context.roundEtag(),new Lenh(UUID.randomUUID(),context.contextRevision(),context.fundRevision()),f.base().actor(),base.principal).body().id());
  var executor=worker(List.of(legacy));executor.tinh(executor.nhan(id).orElseThrow());
  var row=results.trang(id,base.repo.doc(id).getPublishedGeneration(),0).stream().filter(r->r.studentId()==f.a()).findFirst().orElseThrow();
  assertThat(row.format()).isEqualTo(version.endsWith("1")?2:version.endsWith("2")?3:4);
  assertThat(row.amount()).isNotNull();if(!version.endsWith("1"))assertThat(row.amount()).isZero();
  try{assertThat(db().json.readTree(base.repo.doc(id).getKetQuaCongBoJson()).path("formatVersion").asInt()).isEqualTo(1);}catch(Exception e){throw new AssertionError(e);}
 });}
 long enqueue(HsiDuLieuSqlIT.Fixture f){var c=service.nguCanh(f.round());assertThat(c.canStart()).isTrue();return Long.parseLong(service.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),base.principal).body().id());}
 KetQuaXetHoanTatAccess proofs(){return db().context.getBean(KetQuaXetHoanTatAccess.class);}
 KetQuaService read(){return new KetQuaService(base.repo,results,new LuaChonXuatRepository(db().em),db().context.getBean(DotXetRepository.class),db().context.getBean(QuyTacApDungAccess.class),(KetQuaHoanTatService)proofs(),db().json,base.fund.wiring.getBean(NhatKyHocBongWriter.class),db().context.getBean(pbl6.ctsv.foundation.api.StudentClassSource.class));}
 void eligible(HsiDuLieuSqlIT.Fixture f){db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=6 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());}
 ThucThiLanXet.QuyenSoHuu stage(HsiDuLieuSqlIT.Fixture f,long id){var c=worker.nhan(id).orElseThrow();var stageOnly=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.VERSION;}public void hoanTat(long id,long gen,UUID owner){throw new HocBongFailure(503,"SYN_STAGE_ONLY");}};
  assertThatThrownBy(()->worker(List.of(stageOnly)).tinh(c)).hasMessage("SYN_STAGE_ONLY");return c;}
 @Test void fullWorkerPublishesAllValuesHashManifestAuditAndCurrentProof(){base.fixture(f->{eligible(f);long id=enqueue(f);long audit=base.fund.count("hb_nhat_ky");var c=worker.nhan(id).orElseThrow();worker.tinh(c);
  var run=base.repo.doc(id);assertThat(run.getTrangThai()).isEqualTo("succeeded");assertThat(run.getPublishedGeneration()).isEqualTo(c.generation());assertThat(run.getCompletedAt()).isNotNull();assertThat(run.getWorkerOwner()).isNull();assertThat(run.getProcessed()).isEqualTo(2);assertThat(base.fund.count("hb_nhat_ky")).isEqualTo(audit+1);
  assertThat(db().jdbc.queryForObject("SELECT dbo.fn_hb_json_sha256(ket_qua_cong_bo_json) FROM dbo.kkht_lan_xet WHERE id=?",String.class,id)).isEqualTo(run.getResultHash());
  assertThat(db().jdbc.queryForList("SELECT thu_tu_hien_thi FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? ORDER BY thu_tu_hien_thi",Integer.class,id)).containsExactly(1,2);
  assertThat(db().jdbc.queryForList("SELECT thu_hang FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? ORDER BY thu_tu_hien_thi",Integer.class,id)).containsExactly(1,null);
  assertThat(db().jdbc.queryForList("SELECT sinh_vien_id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?",Long.class,id)).containsExactlyInAnyOrder(f.a(),f.b());
  assertThat(db().jdbc.queryForObject("SELECT ket_qua_dieu_kien FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.a())).isEqualTo("DAT");
  assertThat(db().jdbc.queryForObject("SELECT ket_qua_dieu_kien FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.b())).isEqualTo("KHONG_XET");
  var proof=proofs().lanHoanTatMoiNhat(f.round()).orElseThrow();assertThat(proof.runId()).isEqualTo(id);assertThat(service.doc(f.round(),id).resultAvailable()).isTrue();
  full.hoanTat(id,c.generation(),c.owner());assertThat(base.fund.count("hb_nhat_ky")).isEqualTo(audit+1);
 });}
 @Test void zeroEligibleAndNullStudentsAreARealCompletedRun(){base.fixture(f->{long id=enqueue(f);var c=worker.nhan(id).orElseThrow();worker.tinh(c);var r=base.repo.doc(id);
  assertThat(db().jdbc.queryForList("SELECT sinh_vien_id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?",Long.class,id)).containsExactlyInAnyOrder(f.a(),f.b());
  assertThat(db().jdbc.queryForObject("SELECT ket_qua_dieu_kien FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.a())).isEqualTo("KHONG_DAT");
  assertThat(db().jdbc.queryForObject("SELECT ket_qua_dieu_kien FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.b())).isEqualTo("KHONG_XET");
  assertThat(r.getTrangThai()).isEqualTo("succeeded");try{var groups=db().json.readTree(r.getKetQuaCongBoJson()).path("groups");assertThat(groups.get(0).path("eligibleCount").asInt()).isZero();assertThat(groups.get(0).path("studentCount").asInt()).isEqualTo(2);}catch(Exception e){throw new AssertionError(e);}assertThat(proofs().lanHoanTatMoiNhat(f.round())).isPresent();
 });}
 @Test void completeStagingIsNotAProofOrPublicResultUntilAtomicPublish(){base.fixture(f->{eligible(f);long id=enqueue(f);var c=stage(f,id);assertThat(service.doc(f.round(),id).resultAvailable()).isFalse();assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();
  full.hoanTat(id,c.generation(),c.owner());assertThat(service.doc(f.round(),id).resultAvailable()).isTrue();
 });}
 @Test void missingOutputCannotBePublishedAndOldOwnerCannotFinish(){base.fixture(f->{long id=enqueue(f);var c=worker.nhan(id).orElseThrow();assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("RESULT_INTEGRITY_FAILED");
  assertThat(base.repo.doc(id).getCompletedAt()).isNull();assertThatThrownBy(()->full.hoanTat(id,c.generation(),UUID.randomUUID())).hasMessage("RUN_FENCE_LOST");
 });}
 @Test void sourceChangedAfterStagingStalesBeforePublishingEvenWhenNewDataInvalid(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("PREPARED_DATA_CHANGED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void revokedLocalGrantCannotPublishCompleteStaging(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);when(db().roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());db().permissionGranted.set(false);
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("ACCEPTED_WORK_FORBIDDEN");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void newerFailedRunBlocksCurrentProofButKeepsOldHistoryAndGroupOwnership(){base.fixture(f->{long id=enqueue(f);var c=worker.nhan(id).orElseThrow();worker.tinh(c);String manifest=base.repo.doc(id).getKetQuaCongBoJson();long newer=enqueue(f);
  assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();var nc=worker.nhan(newer).orElseThrow();worker.thatBai(nc,new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();
  assertThat(base.repo.doc(id).getKetQuaCongBoJson()).isEqualTo(manifest);assertThat(proofs().cacNhomKhoaNganhDaXetNgoaiDot(f.base().source(),null)).contains(new KetQuaXetHoanTatAccess.NhomKey(f.group().cohort(),f.group().groupId()));assertThat(proofs().cacNhomKhoaNganhDaXetNgoaiDot(f.base().source(),f.round())).isEmpty();
 });}
 @Test void hundredEligibleRemainIntactAcrossTwentyAndAllExportSelectionsAndReplay(){base.fixture(f->{
  eligible(f);long course=db().jdbc.queryForObject("SELECT TOP(1) hoc_phan_id FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",Long.class,f.a(),f.base().source());
  for(int n=0;n<99;n++){
   long student=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN T062 eligible',?)","SYN-T062-"+UUID.randomUUID(),f.group().a());
   db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9.1,N'90',1)",student,f.base().source(),f.group().a());
   db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,6,N'0')",f.external(),"SYN-T062-"+UUID.randomUUID(),f.base().source(),student,course);
   base.fund.hsi.fee(f.external(),student,f.base().source(),"10");
  }
  base.fund.save(f,base.fund.preview(f));long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());var reader=read();var page=reader.danhSach(f.round(),id,new int[]{0,200},"DAT",null,null,null);
  assertThat(page.totalElements()).isEqualTo(100);assertThat(page.items()).hasSize(100);assertThat(page.groups().getFirst().remaining()).startsWith("-");
  var ids=page.items().subList(0,20).stream().map(r->Long.valueOf(r.id())).toList();var explicit=new pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon(page.resultHash(),"explicit",ids);long audits=base.fund.count("hb_nhat_ky");
  assertThat(reader.xemTruoc(f.round(),id,explicit).selectedCount()).isEqualTo(20);assertThat(base.fund.count("hb_nhat_ky")).isEqualTo(audits);UUID key=UUID.randomUUID();
  var first=reader.luu(f.round(),id,explicit,key,"\""+page.resultHash()+"\"",f.base().actor());assertThat(first.replayed()).isFalse();assertThat(first.body().selectedCount()).isEqualTo(20);
  var all=new pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon(page.resultHash(),"all",List.of());var second=reader.luu(f.round(),id,all,UUID.randomUUID(),"\""+page.resultHash()+"\"",f.base().actor());assertThat(second.body().version()).isEqualTo(2);assertThat(second.body().selectedCount()).isEqualTo(100);
  assertThat(reader.luaChon(f.round(),id,Long.parseLong(first.body().id())).resultIds()).isEqualTo(first.body().resultIds());assertThat(reader.danhSach(f.round(),id,new int[]{0,20},"DAT",null,null,null).totalElements()).isEqualTo(100);
  assertThat(reader.luu(f.round(),id,explicit,key,"\"stale-but-well-formed\"",f.base().actor()).body()).isEqualTo(first.body());assertThat(base.fund.count("hb_nhat_ky")).isEqualTo(audits+2);
  assertThatThrownBy(()->reader.luu(f.round(),id,all,key,"\""+page.resultHash()+"\"",f.base().actor())).hasMessage("KEY_REUSED");
  var managed=db().em.unwrap(org.hibernate.engine.spi.SessionImplementor.class).getPersistenceContextInternal().getEntitiesByKey().values();
  assertThat(managed.stream().filter(e->e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet||e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KiemTraDieuKien).count()).isZero();
 });}
 @Test void readsHideStagingAndHistoricalResultsRemainReadableAfterANewerFailure(){base.fixture(f->{long id=enqueue(f);assertThatThrownBy(()->read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null)).hasMessage("RESULT_NOT_AVAILABLE");worker.tinh(worker.nhan(id).orElseThrow());
  var before=read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null);long next=enqueue(f);worker.thatBai(worker.nhan(next).orElseThrow(),new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));assertThat(read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null)).isEqualTo(before);
  assertThatThrownBy(()->read().luu(f.round(),id,new pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon(before.resultHash(),"all",List.of()),UUID.randomUUID(),"\""+before.resultHash()+"\"",f.base().actor())).hasMessage("PREPARED_DATA_CHANGED");
 });}
 @Test void selfConsistentForgedPointsWithCorrectSourceIdsCannotPublish(){base.fixture(f->{eligible(f);long id=enqueue(f);var claim=worker.nhan(id).orElseThrow();
  var badWriter=new LanXetRepository(db().em,db().jdbc){@Override public void them(pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet row,List<DieuKienEngine.KiemTra> checks){
   if(row.getSinhVienId()==f.a())try{
    var original=new KiemTraKetQua(db().json);var basis=db().json.readTree(row.getCanCuJson());
    ((com.fasterxml.jackson.databind.node.ObjectNode)basis.path("academic").path("academicRows").get(0)).put("academicAverage","8").put("conductRaw","80");
    var courses=db().json.convertValue(basis.path("courses"),new com.fasterxml.jackson.core.type.TypeReference<List<DieuKienEngine.HocPhan>>(){});
    var input=new DieuKienEngine.DauVao(row.getSinhVienId(),row.getChuongTrinhId(),new java.math.BigDecimal("8"),new java.math.BigDecimal("80"),true,"CN",row.getHocPhi(),courses,row.getHocPhiPhaiNop(),true,true,true);
    var gate=new DieuKienEngine(db().json).danhGia(base.repo.doc(id).getCauHinhJson(),true,"KHONG_LOC",input);var amount=TienHocBong.tinh(new PhanLoaiEngine(db().json).danhGia(base.repo.doc(id).getCauHinhJson(),gate));
    super.them(new pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet(id,claim.generation(),row.getHocKyId(),row.getKhoaHocId(),row.getNhomCtdtId(),row.getPhienQuyId(),amount,db().json.writeValueAsString(basis),db().json.writeValueAsString(amount.phanLoai().doiChieu()),db().json.writeValueAsString(amount.canCu()),true),gate.dieuKien());return;
   }catch(Exception e){throw new IllegalStateException(e);}super.them(row,checks);
  }};
  var stop=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.VERSION;}public void hoanTat(long id,long gen,UUID owner){throw new HocBongFailure(503,"SYN_STAGE_ONLY");}};
  assertThatThrownBy(()->worker(List.of(stop),badWriter).tinh(claim)).hasMessage("SYN_STAGE_ONLY");
  assertThat(db().jdbc.queryForObject("SELECT loai_hoc_bong FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.a())).isEqualTo("B");
  assertThatThrownBy(()->full.hoanTat(id,claim.generation(),claim.owner())).hasMessage("RESULT_INTEGRITY_FAILED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void emptySourceGroupCanCompleteWithoutInventedStudentsOrMoney(){base.fixture(f->{
  db().jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=NULL WHERE id IN(?,?)",f.a(),f.b());
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET dang_hien_dien_nguon=0 WHERE hoc_ky_id=?",f.base().source());base.fund.save(f,base.fund.preview(f));long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());
  var view=read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null);assertThat(view.totalElements()).isZero();assertThat(view.groups()).singleElement().satisfies(g->{assertThat(g.studentCount()).isZero();assertThat(g.totalAmount()).isEqualTo("0");});assertThat(proofs().lanHoanTatMoiNhat(f.round())).isPresent();
 });}
 @Test void sqlHashUsesExactUtf8AndNotTheDatabaseVarcharCodePage()throws Exception{
  String text=db().json.writeValueAsString(Map.of("reason","Không xét: chưa có điểm trung bình học bổng","name","Nguyễn Tiến"));
  assertThat(db().jdbc.queryForObject("SELECT dbo.fn_hb_json_sha256(?)",String.class,text)).isEqualTo(HoanTatLanXetService.hash(db().json,db().json.readTree(text)));
 }
 @Test void completedProgrammeAvailabilityNeedsNoNationalMajorAndFacultyDriftInvalidatesProof(){base.fixture(f->{
  long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());
  assertThat(proofs().cacChuongTrinhDaXetHocKyFoundationNgoaiDot(f.base().source(),null)).contains(f.group().a(),f.group().b());
  assertThat(proofs().cacChuongTrinhDaXetHocKyFoundationNgoaiDot(f.base().source(),f.round())).doesNotContain(f.group().a(),f.group().b());
  assertThat(proofs().lanHoanTatMoiNhat(f.round())).isPresent();
  String hash=base.repo.doc(id).getResultHash();db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET khoa_quan_ly_id=NULL WHERE id=?",f.group().a());
  assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();assertThat(base.repo.doc(id).getResultHash()).isEqualTo(hash);
 });}
 @Test void catalogueReassignmentCannotSilentlyChangeAnAcceptedCompleteGroup(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);
  db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET khoa_quan_ly_id=NULL WHERE id=?",f.group().a());
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("PREPARED_DATA_CHANGED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void sqlRejectsTerminalInsertInsteadOfBypassingUpdatePublicationGuard(){base.fixture(f->{long id=enqueue(f);
  var columns=db().jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.kkht_lan_xet') AND name NOT IN('id','phien_ban_ky_thuat') ORDER BY column_id",String.class);
  var changed=new HashMap<String,String>();changed.put("lan_chay","lan_chay+1");changed.put("request_id","NEWID()");changed.put("request_hash","REPLICATE('B',43)");changed.put("trang_thai","'succeeded'");changed.put("phase","'finished'");changed.put("dang_hoat_dong","0");changed.put("attempt","1");changed.put("generation","1");changed.put("published_generation","1");changed.put("processed","total");changed.put("completed_at","TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')");changed.put("result_hash","REPLICATE('A',43)");changed.put("ket_qua_cong_bo_json","N'{\"formatVersion\":1,\"dataHash\":\""+"A".repeat(43)+"\",\"groups\":[]}'");
  String names=columns.stream().map(c->"["+c+"]").collect(java.util.stream.Collectors.joining(","));String values=columns.stream().map(c->changed.getOrDefault(c,"["+c+"]")).collect(java.util.stream.Collectors.joining(","));
  assertThatThrownBy(()->db().jdbc.update("INSERT dbo.kkht_lan_xet("+names+") SELECT "+values+" FROM dbo.kkht_lan_xet WHERE id=?",id)).hasStackTraceContaining("RESULT_INTEGRITY_FAILED");
 });}
 @Test void sqlRejectsWrongGroupMetadataEvenWithCorrectGlobalMembershipAndHash(){base.fixture(f->{eligible(f);long id=enqueue(f);var c=stage(f,id);var run=base.repo.doc(id);
  var data=results.trang(id,c.generation(),0).stream().map(r->new XepHangKetQua.Dong(r.id(),r.studentId(),r.cohortId(),r.groupId(),r.status(),r.level(),r.average(),r.conduct(),r.tuition(),r.amount())).toList();
  try{var funds=db().json.convertValue(db().json.readTree(run.getCanCuDuLieu()).path("funds"),new com.fasterxml.jackson.core.type.TypeReference<List<XepHangKetQua.QuyDaDung>>(){});var manifest=db().json.valueToTree(XepHangKetQua.tao().lap(data,funds,"A".repeat(43)));((com.fasterxml.jackson.databind.node.ObjectNode)manifest.path("groups").get(0).path("fund")).put("cohortId","999999");String payload=db().json.writeValueAsString(manifest);String hash=HoanTatLanXetService.hash(db().json,manifest);
   assertThatThrownBy(()->base.repo.hoanTat(run,c.generation(),c.owner(),payload,hash)).hasStackTraceContaining("RESULT_INTEGRITY_FAILED");
  }catch(java.io.IOException e){throw new AssertionError(e);}
 });}
 @Test void sqlRejectsCaseChangedHashEvenOnCaseInsensitiveDatabase(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);var run=base.repo.doc(id);var data=results.trang(id,c.generation(),0).stream().map(r->new XepHangKetQua.Dong(r.id(),r.studentId(),r.cohortId(),r.groupId(),r.status(),r.level(),r.average(),r.conduct(),r.tuition(),r.amount())).toList();
  try{var funds=db().json.convertValue(db().json.readTree(run.getCanCuDuLieu()).path("funds"),new com.fasterxml.jackson.core.type.TypeReference<List<XepHangKetQua.QuyDaDung>>(){});var manifest=XepHangKetQua.tao().lap(data,funds,"A".repeat(43));String json=db().json.writeValueAsString(manifest);String hash=HoanTatLanXetService.hash(db().json,manifest);var bad=new StringBuilder(hash);for(int i=0;i<bad.length();i++)if(Character.isLetter(bad.charAt(i))){char value=bad.charAt(i);bad.setCharAt(i,Character.isUpperCase(value)?Character.toLowerCase(value):Character.toUpperCase(value));break;}
   assertThat(bad.toString()).isNotEqualTo(hash);assertThatThrownBy(()->base.repo.hoanTat(run,c.generation(),c.owner(),json,bad.toString())).hasStackTraceContaining("RESULT_INTEGRITY_FAILED");
  }catch(java.io.IOException e){throw new AssertionError(e);}
 });}
 @Test void sqlSelectionSummaryCannotReturnIdsOutsideItsCheckedMembership(){base.fixture(f->{long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());String hash=base.repo.doc(id).getResultHash();String summary="{\"runId\":\""+id+"\",\"resultHash\":\""+hash+"\",\"resultIds\":[\"999999\"],\"groups\":[],\"selectedCount\":1,\"totalAmount\":\"0\"}";
  assertThatThrownBy(()->db().jdbc.update("INSERT dbo.kkht_lua_chon_xuat(dot_xet_id,lan_xet_id,phien_ban,nguoi_tao_id,request_id,request_hash,result_hash,result_ids_json,tong_hop_json,tao_luc) VALUES(?,?,1,?,NEWID(),REPLICATE('A',43),?,N'[]',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",f.round(),id,f.base().actor().userId(),hash,summary)).hasStackTraceContaining("SELECTION_RESULT_INVALID");
 });}
 @Test void sqlSelectionRequiresTheExactPublishedHashOnCaseInsensitiveDatabase(){base.fixture(f->{long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());String hash=base.repo.doc(id).getResultHash();var changed=new StringBuilder(hash);for(int i=0;i<changed.length();i++)if(Character.isLetter(changed.charAt(i))){char c=changed.charAt(i);changed.setCharAt(i,Character.isUpperCase(c)?Character.toLowerCase(c):Character.toUpperCase(c));break;}
  assertThat(changed.toString()).isNotEqualTo(hash);
  assertThatThrownBy(()->db().jdbc.update("INSERT dbo.kkht_lua_chon_xuat(dot_xet_id,lan_xet_id,phien_ban,nguoi_tao_id,request_id,request_hash,result_hash,result_ids_json,tong_hop_json,tao_luc) VALUES(?,?,1,?,NEWID(),REPLICATE('A',43),?,N'[]',N'{}',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",f.round(),id,f.base().actor().userId(),changed.toString())).hasStackTraceContaining("SELECTION_RESULT_INVALID");
 });}
 @Test void fullPipelineAndReadFiltersCrossTwoPagesWithoutRetainingEntities(){base.fixture(f->{eligible(f);long course=db().jdbc.queryForObject("SELECT TOP(1) hoc_phan_id FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",Long.class,f.a(),f.base().source());
  for(int n=0;n<200;n++){long student=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,?,?)","SYN-T062-PAGE-"+UUID.randomUUID(),"Nguyễn Tiến "+(n==199?"%_[] O'Neil ":"")+n,f.group().a());db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9.1,N'90',1)",student,f.base().source(),f.group().a());db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,6,N'0')",f.external(),"SYN-T062-PAGE-"+UUID.randomUUID(),f.base().source(),student,course);base.fund.hsi.fee(f.external(),student,f.base().source(),"10");}
  base.fund.save(f,base.fund.preview(f));long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());var reader=read();var run=base.repo.doc(id);assertThat(run.getProcessed()).isEqualTo(202);
  assertThat(reader.xemTruoc(f.round(),id,new pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon(run.getResultHash(),"all",List.of())).selectedCount()).isEqualTo(201);
  var last=reader.danhSach(f.round(),id,new int[]{1,200},"DAT",null,null,null);assertThat(last.totalElements()).isEqualTo(201);assertThat(last.items()).singleElement().satisfies(r->assertThat(r.displayOrder()).isEqualTo(201));
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,null).totalElements()).isEqualTo(1);
  var all=reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,null);
  var found=reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"NGUYEN TIEN");assertThat(found.totalElements()).isEqualTo(200);assertThat(found.items()).hasSize(20);assertThat(found.groups()).isEqualTo(all.groups());assertThat(found.resultHash()).isEqualTo(all.resultHash());
  var next=reader.danhSach(f.round(),id,new int[]{1,20},"DAT",null,null,"nguyễn tiến");assertThat(next.totalElements()).isEqualTo(200);assertThat(next.items()).hasSize(20);var originalOrder=reader.danhSach(f.round(),id,new int[]{0,200},"DAT",null,null,null).items().stream().filter(v->v.studentName()!=null&&v.studentName().startsWith("Nguyễn Tiến")).skip(20).limit(20).toList();assertThat(next.items()).containsExactlyElementsOf(originalOrder);
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"%_[] O'Neil").items()).singleElement().satisfies(v->assertThat(v.studentName()).contains("%_[] O'Neil"));
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},"KHONG_XET",null,null,"nguyen tien").totalElements()).isZero();
  long cohort=Long.parseLong(all.groups().getFirst().cohortId()),major=Long.parseLong(all.groups().getFirst().groupId());assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,cohort,major,"nguyen tien").totalElements()).isEqualTo(200);
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,cohort+100000,major,"nguyen tien").totalElements()).isZero();
  db().jdbc.update("UPDATE dbo.sinh_vien SET ho_ten=N'Current source name changed' WHERE id IN (SELECT sinh_vien_id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?)",id);
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"nguyen tien")).isEqualTo(found);assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"Current source name changed").totalElements()).isZero();
  assertThatThrownBy(()->reader.danhSach(f.round()+100000,id,new int[]{0,20},null,null,null,"nguyen")).hasMessage("NOT_FOUND");
  assertThat(db().em.unwrap(org.hibernate.engine.spi.SessionImplementor.class).getPersistenceContextInternal().getEntitiesByKey().values().stream().filter(e->e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet||e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KiemTraDieuKien).count()).isZero();
 });}

 // HBAZ: actual SQL permission resolver; only accepted Auth identity/network is a double.
 record HbazPermission(long grant,FoundationAuthzPort port){}
 HbazPermission canonical(HsiDuLieuSqlIT.Fixture f){
  long user=f.base().actor().userId();db().jdbc.update("INSERT dbo.can_bo(ma_cb,ho_ten,nguoi_dung_id) VALUES(?,N'SYN-HBAZ worker',?)","HB"+UUID.randomUUID().toString().substring(0,8),user);
  long grant=db().jdbc.queryForObject("SET NOCOUNT ON;DECLARE @ids TABLE(id bigint);INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao,la_grant_chuan) OUTPUT INSERTED.id INTO @ids SELECT ?,id,N'HOC_BONG',NULL,0,DATEADD(second,-60,SYSDATETIMEOFFSET()),?,SYSDATETIMEOFFSET(),1 FROM dbo.vai_tro WHERE ma=N'cv_ctsv';SELECT id FROM @ids",Long.class,user,user);
  var port=new pbl6.ctsv.foundation.authz.FoundationAuthzService(new pbl6.ctsv.foundation.authz.PermissionCatalogCache(db().jdbc,java.time.Clock.systemUTC()),new pbl6.ctsv.foundation.authz.AuthzGrantReader(db().jdbc),new pbl6.ctsv.foundation.authz.PermissionResolver());return new HbazPermission(grant,port);
 }
 void revoke(HbazPermission permission){db().jdbc.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den=DATEADD(second,-1,SYSDATETIMEOFFSET()) WHERE id=?",permission.grant());}
 @Test void HBAZ_acceptedLegacyRoleIdRemainsProvenanceWhileCanonicalPermissionRunsTheFullPipeline(){base.fixture(f->{
  eligible(f);long id=enqueue(f),oldRole=base.repo.doc(id).getVaiTroChayId();assertThat(db().jdbc.queryForObject("SELECT ma FROM dbo.vai_tro WHERE id=?",String.class,oldRole)).isEqualTo("hoc_bong_chuyen_vien");
  var permission=canonical(f);var live=publisher(base.fund.wiring.getBean(NhatKyHocBongWriter.class),permission.port());var executor=worker(List.of(live),base.repo,permission.port());executor.tinh(executor.nhan(id).orElseThrow());
  assertThat(base.repo.doc(id).getTrangThai()).isEqualTo("succeeded");assertThat(base.repo.doc(id).getVaiTroChayId()).isEqualTo(oldRole);assertThat(read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null).totalElements()).isEqualTo(2);
 });}
 @Test void HBAZ_revocationAfterClaimPreventsBatchWritesAndTerminatesWithoutPublishing(){base.fixture(f->{
  long id=enqueue(f);var permission=canonical(f);var executor=worker(List.of(full),base.repo,permission.port());var claim=executor.nhan(id).orElseThrow();revoke(permission);
  var failure=catchThrowableOfType(()->executor.tinh(claim),HocBongFailure.class);assertThat(failure).hasMessage("ACCEPTED_WORK_FORBIDDEN");executor.thatBai(claim,failure);
  assertThat(results.dem(id,claim.generation())).isZero();assertThat(base.repo.doc(id).getTrangThai()).isEqualTo("failed");assertThat(base.repo.doc(id).getPublishedGeneration()).isNull();
 });}
 @Test void HBAZ_revocationAfterCompleteStagingPreventsAtomicPublication(){base.fixture(f->{
  long id=enqueue(f);var claim=stage(f,id);var permission=canonical(f);revoke(permission);var live=publisher(base.fund.wiring.getBean(NhatKyHocBongWriter.class),permission.port());
  assertThatThrownBy(()->live.hoanTat(id,claim.generation(),claim.owner())).hasMessage("ACCEPTED_WORK_FORBIDDEN");assertThat(base.repo.doc(id).getPublishedGeneration()).isNull();assertThat(base.repo.doc(id).getCompletedAt()).isNull();assertThat(results.dem(id,claim.generation())).isEqualTo(2);
 });}

 @Test void HBAZ_actionsFollowCurrentFundProofAndKeepHistoryReplayAvailable(){base.fixture(f->{
  eligible(f);long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());var permission=canonical(f);
  var beans=new org.springframework.beans.factory.support.StaticListableBeanFactory();beans.addBean("roots",db().context.getBean(DotXetRepository.class));beans.addBean("runs",base.repo);beans.addBean("proofs",proofs());
  var advice=new pbl6.ctsv.hocbong.web.HocBongAllowedActions(db().json,permission.port(),beans.getBeanProvider(DotXetRepository.class),beans.getBeanProvider(LanXetRepository.class),db().context.getBean(PlatformTransactionManager.class),beans.getBeanProvider(KetQuaXetHoanTatAccess.class));
  var request=new org.springframework.mock.web.MockHttpServletRequest("GET","/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/"+f.round()+"/lan-xet/"+id);
  FoundationAuthzRequestContext.bindIdentity(request,new FoundationAuthzPort.UserIdentity(f.base().actor().userId(),null,1L));
  java.util.function.Supplier<com.fasterxml.jackson.databind.JsonNode> view=()->(com.fasterxml.jackson.databind.JsonNode)advice.beforeBodyWrite(service.doc(f.round(),id),null,org.springframework.http.MediaType.APPLICATION_JSON,org.springframework.http.converter.json.MappingJackson2HttpMessageConverter.class,new org.springframework.http.server.ServletServerHttpRequest(request),new org.springframework.http.server.ServletServerHttpResponse(new org.springframework.mock.web.MockHttpServletResponse()));
  assertThat(view.get().path("allowedActions").toString()).contains("export.confirm");String hash=base.repo.doc(id).getResultHash();
  db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET so_du_ky_truoc=so_du_ky_truoc+1 WHERE hoc_ky_id=? AND khoa_hoc_id=? AND nhom_ctdt_id=?",f.base().source(),f.group().cohort(),f.group().groupId());
  String tag=base.fund.hsi.groups.writer.doc(f.round()).etag();var preview=base.fund.service.xemTruoc(f.round(),f.group().cohort(),f.group().groupId(),tag);base.fund.service.luu(f.round(),f.group().cohort(),f.group().groupId(),tag,preview.fundEtag(),preview.previewRevision(),f.base().actor());
  assertThat(view.get().path("allowedActions").toString()).doesNotContain("export.confirm","selection.confirm").contains("export.replay");assertThat(base.repo.doc(id).getResultHash()).isEqualTo(hash);
 });}

 @Test void changedMembershipBeforeClaimStalesWithoutWritingAnyStudentResult(){base.fixture(f->{long id=enqueue(f);var groups=base.fund.hsi.groups;var current=groups.configured.doc(f.group().groupId());groups.configured.sua(f.group().groupId(),new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Sua(List.of(f.group().a()),groups.configured.nguon(f.group().cohort(),f.group().faculty(),null,f.group().groupId()).catalogRevision()),current.etag(),f.base().actor());assertThat(worker.nhan(id)).isEmpty();assertThat(base.repo.doc(id).getTrangThai()).isEqualTo("stale");assertThat(base.repo.doc(id).getAttempt()).isZero();assertThat(results.dem(id,0)).isZero();});}
 @Test void changedThenRestoredMembersStillRequireAFreshFundVersion(){base.fixture(f->{var groups=base.fund.hsi.groups;long group=f.group().groupId();var v=groups.configured.doc(group);v=groups.configured.sua(group,new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Sua(List.of(f.group().a()),groups.configured.nguon(f.group().cohort(),f.group().faculty(),null,group).catalogRevision()),v.etag(),f.base().actor());groups.configured.sua(group,new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Sua(List.of(f.group().a(),f.group().b()),groups.configured.nguon(f.group().cohort(),f.group().faculty(),null,group).catalogRevision()),v.etag(),f.base().actor());var round=groups.writer.doc(f.round());groups.writer.capNhat(f.round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.Sua(groups.scope.khaDung(f.base().source(),f.round()).revision(),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Selection(List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Key(group,3))),f.base().rule(),true,"KHONG_LOC"),round.etag(),f.base().actor());var ctx=service.nguCanh(f.round());assertThat(ctx.canStart()).isFalse();assertThat(ctx.blockingReasons()).contains("FUND_DATA_NOT_READY");});}
 @Test void completedStudentCannotMoveToAnotherGroupAndBeAwardedAgainInTheSameSemester(){base.fixture(f->{eligible(f);long first=enqueue(f);worker.tinh(worker.nhan(first).orElseThrow());assertThat(base.repo.sinhVienDaXet(f.base().source(),f.round(),Set.of(f.a()))).isFalse();
  var groups=base.fund.hsi.groups;String marker="SYN-NCTDT-TRANSFER-"+UUID.randomUUID();long c=db().insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN Third CTDT',?,?,?,?, 'CN')",marker,f.group().national(),f.group().faculty(),"20"+db().jdbc.queryForObject("SELECT LEFT(ma,2) FROM dbo.hoc_ky WHERE id=?",String.class,f.base().source()),f.base().source());
  var made=groups.configured.tao(new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.Tao("SYN Group C",f.group().cohort(),f.group().faculty(),List.of(c),f.base().source(),java.math.BigDecimal.ZERO,groups.configured.nguon(f.group().cohort(),f.group().faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.base().actor());long group=Long.parseLong(made.view().body().id());
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET chuong_trinh_dao_tao_id=? WHERE sinh_vien_id=? AND hoc_ky_id=?",c,f.a(),f.base().source());
  var second=groups.writer.tao(new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.Tao(f.base().source(),groups.scope.khaDung(f.base().source(),null).revision(),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Selection(List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Key(group,1))),f.base().rule(),true,"KHONG_LOC"),UUID.randomUUID(),f.base().actor()).view();long round=Long.parseLong(second.body().id());
  var p=base.fund.service.xemTruoc(round,f.group().cohort(),group,second.etag());base.fund.service.luu(round,f.group().cohort(),group,second.etag(),p.fundEtag(),p.previewRevision(),f.base().actor());var context=service.nguCanh(round);
  assertThat(base.repo.sinhVienDaXet(f.base().source(),round,Set.of(f.a()))).isTrue();assertThatThrownBy(()->service.gui(round,context.roundEtag(),new Lenh(UUID.randomUUID(),context.contextRevision(),context.fundRevision()),f.base().actor(),base.principal)).hasMessage("SCOPE_GROUP_UNAVAILABLE");assertThat(base.repo.dem(round)).isZero();
  // Deliberately bypass only the Java historical-reservation query; the real SQL publication guard must still reject.
  var blind=new LanXetRepository(db().em,db().jdbc){@Override public boolean sinhVienDaXet(long term,long own,Set<Long> ids){return false;}};var audit=base.fund.wiring.getBean(NhatKyHocBongWriter.class);var roots=db().context.getBean(DotXetRepository.class);var rules=db().context.getBean(QuyTacApDungAccess.class);var facts=base.fund.wiring.getBean(HocVuHocBongTheoKySource.class);var manager=db().context.getBean(PlatformTransactionManager.class);
  var pub=new HoanTatLanXetService(manager,blind,results,roots,groups.writer,rules,base.fund.service,base.auth,db().identities,db().authz,facts,db().json,audit);
  var bypass=new LanXetService(blind,roots,groups.writer,rules,base.fund.service,groups.scope,facts,db().json,audit,List.of(pub),ChinhSachThuLai.macDinh(),()->true);
  var ctx=bypass.nguCanh(round);long run=Long.parseLong(bypass.gui(round,ctx.roundEtag(),new Lenh(UUID.randomUUID(),ctx.contextRevision(),ctx.fundRevision()),f.base().actor(),base.principal).body().id());
  var workerWithBypass=new ThucThiLanXet(manager,blind,roots,groups.writer,bypass,rules,base.fund.service,base.auth,db().identities,db().authz,facts,db().json,audit,List.of(pub));var claim=workerWithBypass.nhan(run).orElseThrow();assertThatThrownBy(()->workerWithBypass.tinh(claim)).hasStackTraceContaining("STUDENT_SEMESTER_ALREADY_COMPLETED");
 });}
}
