package pbl6.ctsv.hocbong.kkht.dotxet;

import java.io.*;
import java.util.*;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.*;
import pbl6.ctsv.hocbong.kkht.banxuat.repository.BanXuatRepository;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;

/** V82/JPA/pipeline/refs use real SQL. All new source, runs, selections, exports and audit roll back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BanXuatSqlIT {
 final HoanTatLanXetSqlIT h=new HoanTatLanXetSqlIT();BanXuatService exports;
 @BeforeAll void setup()throws Exception{h.setup();exports=service(h);}
 @AfterAll void close(){h.close();}
 static BanXuatService service(HoanTatLanXetSqlIT h){return new BanXuatService(new BanXuatRepository(h.db().em),h.base.repo,h.results,h.read(),(KetQuaHoanTatService)h.proofs(),h.db().context.getBean(DotXetRepository.class),h.db().context.getBean(QuyTacApDungAccess.class),h.base.fund.wiring.getBean(NhatKyHocBongWriter.class),h.db().json);}
 long publish(HsiDuLieuSqlIT.Fixture f){h.eligible(f);long id=h.enqueue(f);h.worker.tinh(h.worker.nhan(id).orElseThrow());return id;}
 KetQuaDtos.DaLuu selection(HsiDuLieuSqlIT.Fixture f,long run,List<Long> ids){String hash=h.base.repo.doc(run).getResultHash();return h.read().luu(f.round(),run,new KetQuaDtos.LuaChon(hash,"explicit",ids),UUID.randomUUID(),"\""+hash+"\"",f.base().actor()).body();}
 XacNhan command(String selection){return new XacNhan(UUID.randomUUID(),Long.parseLong(selection),BanXuatExcel.VERSION);}
 ChiTiet confirm(HsiDuLieuSqlIT.Fixture f,long run,KetQuaDtos.DaLuu s){return exports.xacNhan(f.round(),run,command(s.id()),"\""+s.resultHash()+"\"",f.base().actor()).body();}
 byte[] workbook(HsiDuLieuSqlIT.Fixture f,long run,ChiTiet e){var c=exports.chuanBi(f.round(),run,Long.parseLong(e.id()));try(var file=new BanXuatExcel().tao(c,ids->exports.trang(f.round(),run,c,ids));var out=new ByteArrayOutputStream()){file.saoChep(out);return out.toByteArray();}catch(IOException failure){throw new AssertionError(failure);}}
 @Test void HPKX_eligibleMissingMoneyExportsBlankCellsAndKeepsSelectionReplay(){h.base.fixture(f->{
  h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  long run=publish(f);var all=h.read().danhSach(f.round(),run,new int[]{0,20},"DAT",null,null,null);var s=selection(f,run,all.items().stream().map(r->Long.valueOf(r.id())).toList());
  assertThat(s.selectedCount()).isEqualTo(1);assertThat(s.totalAmount()).isNull();var c=command(s.id());var first=exports.xacNhan(f.round(),run,c,"\""+s.resultHash()+"\"",f.base().actor());
  assertThat(exports.xacNhan(f.round(),run,c,"\"stale\"",f.base().actor()).body()).isEqualTo(first.body());
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(workbook(f,run,first.body())))){
   assertThat(book.getSheet("Danh sách").getRow(1).getCell(0).getNumericCellValue()).isEqualTo(1);
   assertThat(book.getSheet("Danh sách").getRow(1).getCell(10).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.BLANK);
   for(int column:List.of(11,12))assertThat(book.getSheet("Quỹ nhóm").getRow(1).getCell(column).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.BLANK);
  }catch(IOException e){throw new AssertionError(e);}
 });}
 @Test void hundredEligibleTwentyAndTwentyFiveRemainExactWithNoCopiedPayload(){h.base.fixture(f->{
  h.eligible(f);h.db().jdbc.update("UPDATE dbo.sinh_vien SET ho_ten=N'SYN T091a frozen' WHERE id=?",f.a());long course=h.db().jdbc.queryForObject("SELECT TOP(1) hoc_phan_id FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",Long.class,f.a(),f.base().source());
  for(int n=0;n<99;n++){
   long student=h.db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN T091a eligible',?)","SYN-T091A-"+UUID.randomUUID(),f.group().a());
   h.db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9.1,N'90',1)",student,f.base().source(),f.group().a());
   h.db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,6,N'0')",f.external(),"SYN-T091A-"+UUID.randomUUID(),f.base().source(),student,course);h.base.fund.hsi.fee(f.external(),student,f.base().source(),"10");
  }
  h.base.fund.save(f,h.base.fund.preview(f));long run=publish(f);var full=h.read().danhSach(f.round(),run,new int[]{0,200},"DAT",null,null,null);assertThat(full.totalElements()).isEqualTo(100);
  var ids=full.items().stream().map(r->Long.valueOf(r.id())).toList();var s1=selection(f,run,ids.subList(0,20));var e1=confirm(f,run,s1);var s2=selection(f,run,ids.subList(0,25));var e2=confirm(f,run,s2);
  assertThat(e1.selectionId()).isEqualTo(s1.id());assertThat(e2.selectionId()).isEqualTo(s2.id());
  h.db().jdbc.update("UPDATE dbo.sinh_vien SET ho_ten=N'CURRENT CHANGED' WHERE id=?",f.a());h.db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'CURRENT PROGRAMME CHANGED' WHERE id=?",f.group().a());
  for(var entry:Map.of(e1,20,e2,25).entrySet())try(var book=WorkbookFactory.create(new ByteArrayInputStream(workbook(f,run,entry.getKey())))){
   var sheet=book.getSheet("Danh sách");assertThat(sheet.getLastRowNum()).isEqualTo(entry.getValue());var actual=java.util.stream.IntStream.rangeClosed(1,entry.getValue()).mapToObj(n->sheet.getRow(n).getCell(1).getStringCellValue()).toList();assertThat(actual).containsExactlyElementsOf(full.items().subList(0,entry.getValue()).stream().map(r->r.studentNumber()).toList());assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).doesNotContain("CURRENT");assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).doesNotContain("CURRENT");assertThat(book.getSheet("Quỹ nhóm")).isNotNull();
  }catch(IOException failure){throw new AssertionError(failure);}
  assertThat(h.read().danhSach(f.round(),run,new int[]{0,20},"DAT",null,null,null).totalElements()).isEqualTo(100);
  assertThat(h.db().jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.hb_ban_xuat') ORDER BY column_id",String.class)).containsExactly("id","lan_xet_id","lua_chon_xuat_id","phien_mau","nguoi_tao_id","request_id","request_hash","tao_luc");
 });}
 @Test void replayLookupAndOldDownloadDoNotDependOnNewerFailedRun(){h.base.fixture(f->{
  long run=publish(f);var full=h.read().danhSach(f.round(),run,new int[]{0,20},"DAT",null,null,null);var saved=selection(f,run,full.items().stream().map(r->Long.valueOf(r.id())).toList());var command=command(saved.id());var first=exports.xacNhan(f.round(),run,command,"\""+saved.resultHash()+"\"",f.base().actor());long audit=h.base.fund.count("hb_nhat_ky");
  long next=h.enqueue(f);h.worker.thatBai(h.worker.nhan(next).orElseThrow(),new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));
  var replay=exports.xacNhan(f.round(),run,command,"\"stale\"",f.base().actor());assertThat(replay.replayed()).isTrue();assertThat(replay.body()).isEqualTo(first.body());
  assertThat(exports.lenh(f.round(),run,command.requestId(),f.base().actor())).isEqualTo(first.body());assertThat(workbook(f,run,first.body())).isNotEmpty();
  assertThatThrownBy(()->exports.xacNhan(f.round(),run,command(saved.id()),"\""+saved.resultHash()+"\"",f.base().actor())).hasMessage("PREPARED_DATA_CHANGED");
  assertThat(h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE loai_doi_tuong=N'hb_ban_xuat' AND doi_tuong_id=?",Long.class,Long.parseLong(first.body().id()))).isEqualTo(1);
 });}
 @Test void mismatchedScopeActorKeyAndStaleTagCannotCreateExports(){h.base.fixture(f->{
  long run=publish(f);var all=h.read().danhSach(f.round(),run,new int[]{0,20},"DAT",null,null,null);var s=selection(f,run,all.items().stream().map(r->Long.valueOf(r.id())).toList());var c=command(s.id());var e=exports.xacNhan(f.round(),run,c,"\""+s.resultHash()+"\"",f.base().actor());
  assertThatThrownBy(()->exports.doc(f.round()+9999,run,Long.parseLong(e.body().id()))).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->exports.lenh(f.round(),run,c.requestId(),new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(f.base().actor().userId()+9999,null,f.base().actor().roleId()))).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->exports.xacNhan(f.round(),run,new XacNhan(c.requestId(),c.selectionId()+9999,c.templateVersion()),"\""+s.resultHash()+"\"",f.base().actor())).hasMessage("KEY_REUSED");
  assertThatThrownBy(()->exports.xacNhan(f.round(),run,command(s.id()),"\"stale\"",f.base().actor())).hasMessage("VERSION_CONFLICT");
  assertThat(exports.lichSu(f.round(),run,new int[]{0,20}).items()).hasSize(1);
 });}
 @Test void sqlRejectsChangingAnExportAndForeignKeysNeverCascade(){h.base.fixture(f->{
  long run=publish(f);var all=h.read().danhSach(f.round(),run,new int[]{0,20},"DAT",null,null,null);var e=confirm(f,run,selection(f,run,all.items().stream().map(r->Long.valueOf(r.id())).toList()));
  assertThat(h.db().jdbc.queryForList("SELECT delete_referential_action FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID('dbo.hb_ban_xuat')",Integer.class)).containsOnly(0).hasSize(3);
  assertThatThrownBy(()->h.db().jdbc.update("UPDATE dbo.hb_ban_xuat SET phien_mau=phien_mau WHERE id=?",Long.parseLong(e.id()))).hasMessageContaining("EXPORT_APPEND_ONLY");
 });}
 @Test void sqlRejectsReferencesToASelectionFromAnotherRun(){h.base.fixture(f->{
  long old=publish(f);var all=h.read().danhSach(f.round(),old,new int[]{0,20},"DAT",null,null,null);var s=selection(f,old,all.items().stream().map(r->Long.valueOf(r.id())).toList());long next=publish(f);
  assertThatThrownBy(()->h.db().jdbc.update("INSERT dbo.hb_ban_xuat(lan_xet_id,lua_chon_xuat_id,phien_mau,nguoi_tao_id,request_id,request_hash,tao_luc) VALUES(?,?,?, ?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",next,Long.parseLong(s.id()),BanXuatExcel.VERSION,f.base().actor().userId(),UUID.randomUUID(),"A".repeat(43))).hasMessageContaining("EXPORT_REFERENCE_INVALID");
 });}
}
