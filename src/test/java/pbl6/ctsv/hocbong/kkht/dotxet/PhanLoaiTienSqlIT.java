package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.hocbong.kkht.xet.entity.KetQuaXet;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;

/** Real SQL/JPA/source and immutable output. Future full pipeline/Auth remain the T05.1 test doubles. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhanLoaiTienSqlIT {
 final LanXetSqlIT runs=new LanXetSqlIT();
 ChuanBiDotXetSqlIT db(){return runs.db();}
 @BeforeAll void setup()throws Exception{runs.setup();}
 @AfterAll void close(){runs.close();}
 void eligible(HsiDuLieuSqlIT.Fixture f,String average,String conduct,String fee){
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=?,diem_ren_luyen_nguon=? WHERE sinh_vien_id=? AND hoc_ky_id=?",new BigDecimal(average),conduct,f.a(),f.base().source());
  db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=6 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=? WHERE sinh_vien_id=? AND hoc_ky_id=?",new BigDecimal(fee),f.a(),f.base().source());
  runs.fund.save(f,runs.fund.preview(f));
 }
 @ParameterizedTest @CsvSource({"9.2,85,123.1234567890,B,147.7481481468,148","9.2,70,123.1234567890,C,123.123456789,123","9,90,0.3333333333,A,0.49999999995,0","9,90,0.3333333334,A,0.5000000001,1","9,90,0,A,0,0"})
 void workerStagesExactClassificationMoneyAndNullException(String average,String conduct,String fee,String level,String raw,String rounded){runs.fixture(f->{
  eligible(f,average,conduct,fee);long id=runs.enqueue(f);var claim=runs.work.nhan(id).orElseThrow();assertThatThrownBy(()->runs.work.tinh(claim)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  var row=db().jdbc.queryForMap("SELECT dinh_dang_ket_qua,ket_qua_dieu_kien,trang_thai,loai_hoc_bong,so_tien_chua_lam_tron,CONVERT(varchar(38),so_tien_tu_dong) amount FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.a());
  assertThat(row.get("dinh_dang_ket_qua")).isEqualTo(2);assertThat(row.get("ket_qua_dieu_kien")).isEqualTo("DAT");assertThat(row.get("loai_hoc_bong")).isEqualTo(level);assertThat(row.get("so_tien_chua_lam_tron")).isEqualTo(raw);assertThat(row.get("amount")).isEqualTo(rounded);
  var excluded=db().jdbc.queryForMap("SELECT trang_thai,loai_hoc_bong,so_tien_tu_dong FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.b());assertThat(excluded.get("trang_thai")).isEqualTo("KHONG_XET");assertThat(excluded.get("loai_hoc_bong")).isNull();assertThat(excluded.get("so_tien_tu_dong")).isNull();
  var view=runs.service.doc(f.round(),id);assertThat(view.phase()).isEqualTo("amounts");assertThat(view.progress().processed()).isEqualTo(2);assertThat(view.resultAvailable()).isFalse();assertThat(view.completedAt()).isNull();
 });}
 @Test void retakeFailureDoesNotGetAClassificationOrZeroMoney(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();assertThatThrownBy(()->runs.work.tinh(c)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  var row=db().jdbc.queryForMap("SELECT ket_qua_dieu_kien,trang_thai,loai_hoc_bong,he_so_hoc_phi,so_tien_chua_lam_tron,so_tien_tu_dong,phan_loai_json,can_cu_tien_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.a());assertThat(row.get("ket_qua_dieu_kien")).isEqualTo("KHONG_DAT");assertThat(row.get("trang_thai")).isEqualTo("KHONG_DAT");for(String field:List.of("loai_hoc_bong","he_so_hoc_phi","so_tien_chua_lam_tron","so_tien_tu_dong","can_cu_tien_json"))assertThat(row.get(field)).isNull();assertThat(row.get("phan_loai_json")).isEqualTo("[]");
 });}
 @ParameterizedTest @CsvSource({"6.9,90,KHONG_DAT,none","9.2,85,DAT,B"})
 void inheritedEmptyGatesKeepLevelThresholdsAndAcceptedSnapshot(String average,String conduct,String status,String level){runs.fixture(f->{
  var rules=db().context.getBean(pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService.class);
  var parent=new pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper.QuyTacJsonCodec(db().json).command2(db().em.find(pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac.class,f.base().rule()));
  var child=rules.tao(new pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos.CommandV2(parent.decisionNumber(),parent.legalBasis(),parent.effectiveFrom(),parent.effectiveTo(),f.base().rule(),List.of(),parent.levels()),f.base().actor());
  var command=runs.fund.hsi.groups.command(f.base(),f.group());
  var updated=runs.fund.hsi.groups.writer.capNhat(f.round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.Sua(command.catalogRevision(),command.scope(),Long.parseLong(child.body().id()),false,"KHONG_LOC"),f.tag(),f.base().actor());
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=?,diem_ren_luyen_nguon=? WHERE sinh_vien_id=? AND hoc_ky_id=?",new BigDecimal(average),conduct,f.a(),f.base().source());
  var preview=runs.fund.service.xemTruoc(f.round(),f.group().cohort(),f.group().groupId(),updated.etag());
  runs.fund.service.luu(f.round(),f.group().cohort(),f.group().groupId(),updated.etag(),preview.fundEtag(),preview.previewRevision(),f.base().actor());
  long id=runs.enqueue(f);
  // A later sibling has all original gates, including the failing retake. It must not replace the accepted empty-gate snapshot.
  rules.tao(new pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos.CommandV2(parent.decisionNumber(),parent.legalBasis(),parent.effectiveFrom(),parent.effectiveTo(),f.base().rule(),parent.conditions(),parent.levels()),f.base().actor());
  var claim=runs.work.nhan(id).orElseThrow();assertThatThrownBy(()->runs.work.tinh(claim)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  var result=db().jdbc.queryForMap("SELECT id,ket_qua_dieu_kien,trang_thai,loai_hoc_bong,so_tien_tu_dong,ly_do FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.a());
  assertThat(result.get("ket_qua_dieu_kien")).isEqualTo("DAT");assertThat(result.get("trang_thai")).isEqualTo(status);
  assertThat(result.get("loai_hoc_bong")).isEqualTo(level.equals("none")?null:level);
  if(level.equals("none")){assertThat(result.get("so_tien_tu_dong")).isNull();assertThat(result.get("ly_do")).isEqualTo("Không đạt ngưỡng phân loại học bổng");}else assertThat(result.get("so_tien_tu_dong")).isEqualTo(new BigDecimal("148"));
  assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_kiem_tra_dieu_kien WHERE ket_qua_id=?",Long.class,result.get("id"))).isZero();
 });}
 @ParameterizedTest @CsvSource({"0.3333333333,1.5","0.3333333334,1.5","123456789012345678.1234567890,1.2345","999999999999999999.9999999999,999999999999999.9999","1.9999999999,1.9999","0,999999999999999.9999","10000.0000000001,999999999999999.9999"})
 void sqlExactFunctionAgreesWithIndependentBigDecimal(String fee,String factor){
  var raw=new BigDecimal(fee).multiply(new BigDecimal(factor));var expected=raw.stripTrailingZeros().toPlainString();var row=db().jdbc.queryForMap("SELECT chua_lam_tron,CONVERT(varchar(38),tu_dong) rounded FROM dbo.fn_hb_kkht_tien(?,?)",new BigDecimal(fee),new BigDecimal(factor));assertThat(row.get("chua_lam_tron")).isEqualTo(expected);assertThat(row.get("rounded")).isEqualTo(raw.setScale(0,RoundingMode.HALF_UP).toPlainString());
 }
 TienHocBong.KetQua amount(HsiDuLieuSqlIT.Fixture f,long run){
  var input=new DieuKienEngine.DauVao(f.a(),f.group().a(),new BigDecimal("9.2"),new BigDecimal("85"),true,"CN",new BigDecimal("123.1234567890"),List.of());
  return TienHocBong.tinh(new PhanLoaiEngine(db().json).danhGia(runs.repo.doc(run).getCauHinhJson(),new DieuKienEngine.KetQua(input,"DAT",null,List.of())));
 }
 KetQuaXet row(HsiDuLieuSqlIT.Fixture f,long id,long generation,TienHocBong.KetQua amount,String trace,String money){
  long version=Long.parseLong(runs.fund.service.danhSach(f.round()).groups().getFirst().fund().current().id());
  return new KetQuaXet(id,generation,f.base().source(),f.group().cohort(),f.group().groupId(),version,amount,"{}",trace,money);
 }
 String encode(Object value){try{return db().json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
 @Test void sqlRejectsWrongRoundedAmount(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);var bad=new TienHocBong.KetQua(a.phanLoai(),a.chuaLamTron(),a.tuDong().add(BigDecimal.ONE),a.canCu());
  assertThatThrownBy(()->runs.repo.them(row(f,id,c.generation(),bad,encode(a.phanLoai().doiChieu()),encode(a.canCu())),List.of())).hasStackTraceContaining("DERIVED_AMOUNT_INVALID");
 });}
 @Test void sqlRejectsWrongSnapshotFactor(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);var p=a.phanLoai();var wrong=new PhanLoaiEngine.KetQua(p.dieuKien(),p.trangThai(),p.lyDo(),p.loai(),new BigDecimal("1.5"),p.doiChieu());var bad=TienHocBong.tinh(wrong);
  assertThatThrownBy(()->runs.repo.them(row(f,id,c.generation(),bad,encode(p.doiChieu()),encode(bad.canCu())),List.of())).hasStackTraceContaining("DERIVED_CLASSIFICATION_INVALID");
 });}
 @Test void sqlRejectsWrongLevelTrace(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);String trace=encode(a.phanLoai().doiChieu()).replace("\"diemHocBongToiThieu\":\"9\"","\"diemHocBongToiThieu\":\"1\"");
  assertThatThrownBy(()->runs.repo.them(row(f,id,c.generation(),a,trace,encode(a.canCu())),List.of())).hasStackTraceContaining("DERIVED_CLASSIFICATION_INVALID");
 });}
 @Test void sqlRejectsMoneyBasisWithDifferentRounding(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);
  assertThatThrownBy(()->runs.repo.them(row(f,id,c.generation(),a,encode(a.phanLoai().doiChieu()),encode(a.canCu()).replace("HALF_UP","HALF_DOWN")),List.of())).hasStackTraceContaining("DERIVED_AMOUNT_INVALID");
 });}
 @Test void sqlRejectsMissingTraceInsteadOfCheckUnknown(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);
  assertThatThrownBy(()->runs.repo.them(row(f,id,c.generation(),a,null,encode(a.canCu())),List.of())).hasStackTraceContaining("ck_kkht_result_derived");
 });}
 @Test void formatOneConstructorRetainsLegacyMeaningAndNullDerivedFields(){runs.fixture(f->{long id=runs.enqueue(f);var c=runs.work.nhan(id).orElseThrow();var a=amount(f,id);long fund=Long.parseLong(runs.fund.service.danhSach(f.round()).groups().getFirst().fund().current().id());
  runs.repo.them(new KetQuaXet(id,c.generation(),f.base().source(),f.group().cohort(),f.group().groupId(),fund,a.phanLoai().dieuKien(),"{}"),List.of());
  var row=db().jdbc.queryForMap("SELECT dinh_dang_ket_qua,ket_qua_dieu_kien,loai_hoc_bong,so_tien_tu_dong,phan_loai_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?",id);assertThat(row.get("dinh_dang_ket_qua")).isEqualTo(1);for(String field:List.of("ket_qua_dieu_kien","loai_hoc_bong","so_tien_tu_dong","phan_loai_json"))assertThat(row.get(field)).isNull();
 });}
}
