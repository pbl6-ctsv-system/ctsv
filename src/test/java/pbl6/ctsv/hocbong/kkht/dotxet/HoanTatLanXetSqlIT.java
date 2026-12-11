package pbl6.ctsv.hocbong.kkht.dotxet;
import java.util.*;
import org.junit.jupiter.api.*;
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
 ChuanBiDotXetSqlIT db(){return base.db();}
 @BeforeAll void setup()throws Exception{base.setup();results=new KetQuaRepository(db().em,db().jdbc);full=publisher(base.fund.wiring.getBean(NhatKyHocBongWriter.class));service=base.service(List.of(full),base.fund.wiring.getBean(NhatKyHocBongWriter.class));worker=worker(List.of(full));}
 HoanTatLanXetService publisher(NhatKyHocBongWriter audit){return new HoanTatLanXetService(db().context.getBean(PlatformTransactionManager.class),base.repo,results,db().context.getBean(DotXetRepository.class),base.fund.hsi.groups.writer,db().context.getBean(QuyTacApDungAccess.class),base.fund.service,base.auth,db().identities,db().roles,base.fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,audit);}
 ThucThiLanXet worker(List<HoanTatQuyTrinh> pipelines){return worker(pipelines,base.repo);}
 ThucThiLanXet worker(List<HoanTatQuyTrinh> pipelines,LanXetRepository repo){return new ThucThiLanXet(db().context.getBean(PlatformTransactionManager.class),repo,db().context.getBean(DotXetRepository.class),base.fund.hsi.groups.writer,service,db().context.getBean(QuyTacApDungAccess.class),base.fund.service,base.auth,db().identities,db().roles,base.fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,base.fund.wiring.getBean(NhatKyHocBongWriter.class),pipelines);}
 @AfterAll void close(){base.close();}
 long enqueue(HsiDuLieuSqlIT.Fixture f){var c=service.nguCanh(f.round());assertThat(c.canStart()).isTrue();return Long.parseLong(service.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),base.principal).body().id());}
 KetQuaXetHoanTatAccess proofs(){return db().context.getBean(KetQuaXetHoanTatAccess.class);}
 KetQuaService read(){return new KetQuaService(base.repo,results,new LuaChonXuatRepository(db().em),db().context.getBean(DotXetRepository.class),db().context.getBean(QuyTacApDungAccess.class),(KetQuaHoanTatService)proofs(),db().json,base.fund.wiring.getBean(NhatKyHocBongWriter.class));}
 void eligible(HsiDuLieuSqlIT.Fixture f){db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=6 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());}
 ThucThiLanXet.QuyenSoHuu stage(HsiDuLieuSqlIT.Fixture f,long id){var c=worker.nhan(id).orElseThrow();var stageOnly=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.VERSION;}public void hoanTat(long id,long gen,UUID owner){throw new HocBongFailure(503,"SYN_STAGE_ONLY");}};
  assertThatThrownBy(()->worker(List.of(stageOnly)).tinh(c)).hasMessage("SYN_STAGE_ONLY");return c;}
 @Test void fullWorkerPublishesAllValuesHashManifestAuditAndCurrentProof(){base.fixture(f->{eligible(f);long id=enqueue(f);long audit=base.fund.count("hb_nhat_ky");var c=worker.nhan(id).orElseThrow();worker.tinh(c);
  var run=base.repo.doc(id);assertThat(run.getTrangThai()).isEqualTo("succeeded");assertThat(run.getPublishedGeneration()).isEqualTo(c.generation());assertThat(run.getCompletedAt()).isNotNull();assertThat(run.getWorkerOwner()).isNull();assertThat(run.getProcessed()).isEqualTo(2);assertThat(base.fund.count("hb_nhat_ky")).isEqualTo(audit+1);
  assertThat(db().jdbc.queryForObject("SELECT dbo.fn_hb_json_sha256(ket_qua_cong_bo_json) FROM dbo.kkht_lan_xet WHERE id=?",String.class,id)).isEqualTo(run.getResultHash());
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
 @Test void revokedLocalGrantCannotPublishCompleteStaging(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);when(db().roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("ACCEPTED_WORK_FORBIDDEN");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void newerFailedRunBlocksCurrentProofButKeepsOldHistoryAndGroupOwnership(){base.fixture(f->{long id=enqueue(f);var c=worker.nhan(id).orElseThrow();worker.tinh(c);String manifest=base.repo.doc(id).getKetQuaCongBoJson();long newer=enqueue(f);
  assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();var nc=worker.nhan(newer).orElseThrow();worker.thatBai(nc,new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));assertThat(proofs().lanHoanTatMoiNhat(f.round())).isEmpty();
  assertThat(base.repo.doc(id).getKetQuaCongBoJson()).isEqualTo(manifest);assertThat(proofs().cacNhomKhoaNganhDaXetNgoaiDot(f.base().source(),null)).contains(new KetQuaXetHoanTatAccess.NhomKey(f.group().cohort(),f.group().major()));assertThat(proofs().cacNhomKhoaNganhDaXetNgoaiDot(f.base().source(),f.round())).isEmpty();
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
    var courses=db().json.convertValue(basis.path("courses"),new com.fasterxml.jackson.core.type.TypeReference<List<DieuKienEngine.HocPhan>>(){});
    var input=new DieuKienEngine.DauVao(row.getSinhVienId(),row.getChuongTrinhId(),new java.math.BigDecimal("8"),new java.math.BigDecimal("80"),true,"CN",row.getHocPhi(),courses);
    var gate=new DieuKienEngine(db().json).danhGia(base.repo.doc(id).getCauHinhJson(),true,"KHONG_LOC",input);var amount=TienHocBong.tinh(new PhanLoaiEngine(db().json).danhGia(base.repo.doc(id).getCauHinhJson(),gate));
    super.them(new pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet(id,claim.generation(),row.getHocKyId(),row.getKhoaHocId(),row.getNganhNoiBoId(),row.getPhienQuyId(),amount,row.getCanCuJson(),db().json.writeValueAsString(amount.phanLoai().doiChieu()),db().json.writeValueAsString(amount.canCu())),gate.dieuKien());return;
   }catch(Exception e){throw new IllegalStateException(e);}super.them(row,checks);
  }};
  var stop=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.VERSION;}public void hoanTat(long id,long gen,UUID owner){throw new HocBongFailure(503,"SYN_STAGE_ONLY");}};
  assertThatThrownBy(()->worker(List.of(stop),badWriter).tinh(claim)).hasMessage("SYN_STAGE_ONLY");
  assertThat(db().jdbc.queryForObject("SELECT loai_hoc_bong FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.a())).isEqualTo("B");
  assertThatThrownBy(()->full.hoanTat(id,claim.generation(),claim.owner())).hasMessage("RESULT_INTEGRITY_FAILED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void emptySourceGroupCanCompleteWithoutInventedStudentsOrMoney(){base.fixture(f->{
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET dang_hien_dien_nguon=0 WHERE hoc_ky_id=?",f.base().source());base.fund.save(f,base.fund.preview(f));long id=enqueue(f);worker.tinh(worker.nhan(id).orElseThrow());
  var view=read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null);assertThat(view.totalElements()).isZero();assertThat(view.groups()).singleElement().satisfies(g->{assertThat(g.studentCount()).isZero();assertThat(g.totalAmount()).isEqualTo("0");});assertThat(proofs().lanHoanTatMoiNhat(f.round())).isPresent();
 });}
 @Test void sqlHashUsesExactUtf8AndNotTheDatabaseVarcharCodePage()throws Exception{
  String text=db().json.writeValueAsString(Map.of("reason","Không xét: chưa có điểm trung bình học bổng","name","Nguyễn Tiến"));
  assertThat(db().jdbc.queryForObject("SELECT dbo.fn_hb_json_sha256(?)",String.class,text)).isEqualTo(HoanTatLanXetService.hash(db().json,db().json.readTree(text)));
 }
 @Test void catalogueReassignmentCannotSilentlyChangeAnAcceptedCompleteGroup(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);
  db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_noi_bo_id=NULL WHERE id=?",f.group().a());
  assertThatThrownBy(()->full.hoanTat(id,c.generation(),c.owner())).hasMessage("PREPARED_DATA_CHANGED");assertThat(base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void sqlRejectsTerminalInsertInsteadOfBypassingUpdatePublicationGuard(){base.fixture(f->{long id=enqueue(f);
  var columns=db().jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.kkht_lan_xet') AND name NOT IN('id','phien_ban_ky_thuat') ORDER BY column_id",String.class);
  var changed=new HashMap<String,String>();changed.put("lan_chay","lan_chay+1");changed.put("request_id","NEWID()");changed.put("request_hash","REPLICATE('B',43)");changed.put("trang_thai","'succeeded'");changed.put("phase","'finished'");changed.put("dang_hoat_dong","0");changed.put("attempt","1");changed.put("generation","1");changed.put("published_generation","1");changed.put("processed","total");changed.put("completed_at","TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')");changed.put("result_hash","REPLICATE('A',43)");changed.put("ket_qua_cong_bo_json","N'{\"formatVersion\":1,\"dataHash\":\""+"A".repeat(43)+"\",\"groups\":[]}'");
  String names=columns.stream().map(c->"["+c+"]").collect(java.util.stream.Collectors.joining(","));String values=columns.stream().map(c->changed.getOrDefault(c,"["+c+"]")).collect(java.util.stream.Collectors.joining(","));
  assertThatThrownBy(()->db().jdbc.update("INSERT dbo.kkht_lan_xet("+names+") SELECT "+values+" FROM dbo.kkht_lan_xet WHERE id=?",id)).hasStackTraceContaining("RESULT_INTEGRITY_FAILED");
 });}
 @Test void sqlRejectsWrongGroupMetadataEvenWithCorrectGlobalMembershipAndHash(){base.fixture(f->{eligible(f);long id=enqueue(f);var c=stage(f,id);var run=base.repo.doc(id);
  var data=results.trang(id,c.generation(),0).stream().map(r->new XepHangKetQua.Dong(r.id(),r.studentId(),r.cohortId(),r.internalMajorId(),r.status(),r.level(),r.average(),r.conduct(),r.tuition(),r.amount())).toList();
  try{var funds=db().json.convertValue(db().json.readTree(run.getCanCuDuLieu()).path("funds"),new com.fasterxml.jackson.core.type.TypeReference<List<XepHangKetQua.QuyDaDung>>(){});var manifest=db().json.valueToTree(XepHangKetQua.tao().lap(data,funds,"A".repeat(43)));((com.fasterxml.jackson.databind.node.ObjectNode)manifest.path("groups").get(0).path("fund")).put("cohortId","999999");String payload=db().json.writeValueAsString(manifest);String hash=HoanTatLanXetService.hash(db().json,manifest);
   assertThatThrownBy(()->base.repo.hoanTat(run,c.generation(),c.owner(),payload,hash)).hasStackTraceContaining("RESULT_INTEGRITY_FAILED");
  }catch(java.io.IOException e){throw new AssertionError(e);}
 });}
 @Test void sqlRejectsCaseChangedHashEvenOnCaseInsensitiveDatabase(){base.fixture(f->{long id=enqueue(f);var c=stage(f,id);var run=base.repo.doc(id);var data=results.trang(id,c.generation(),0).stream().map(r->new XepHangKetQua.Dong(r.id(),r.studentId(),r.cohortId(),r.internalMajorId(),r.status(),r.level(),r.average(),r.conduct(),r.tuition(),r.amount())).toList();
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
  long cohort=Long.parseLong(all.groups().getFirst().cohortId()),major=Long.parseLong(all.groups().getFirst().internalMajorId());assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,cohort,major,"nguyen tien").totalElements()).isEqualTo(200);
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,cohort+100000,major,"nguyen tien").totalElements()).isZero();
  db().jdbc.update("UPDATE dbo.sinh_vien SET ho_ten=N'Current source name changed' WHERE id IN (SELECT sinh_vien_id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?)",id);
  assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"nguyen tien")).isEqualTo(found);assertThat(reader.danhSach(f.round(),id,new int[]{0,20},null,null,null,"Current source name changed").totalElements()).isZero();
  assertThatThrownBy(()->reader.danhSach(f.round()+100000,id,new int[]{0,20},null,null,null,"nguyen")).hasMessage("NOT_FOUND");
  assertThat(db().em.unwrap(org.hibernate.engine.spi.SessionImplementor.class).getPersistenceContextInternal().getEntitiesByKey().values().stream().filter(e->e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet||e instanceof pbl6.ctsv.hocbong.kkht.xet.entity.KiemTraDieuKien).count()).isZero();
 });}
}
