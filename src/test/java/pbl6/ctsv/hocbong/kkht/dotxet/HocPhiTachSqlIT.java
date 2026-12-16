package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import static org.assertj.core.api.Assertions.*;

/** HPTS real SQL/JPA/worker/publish/selection; accepted Auth identity is a fixture double. All writes rollback. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HocPhiTachSqlIT {
 final HoanTatLanXetSqlIT h=new HoanTatLanXetSqlIT();
 @BeforeAll void setup()throws Exception{h.setup();}
 @AfterAll void close(){h.close();}
 void fees(HsiDuLieuSqlIT.Fixture f,String due,String paid){
  h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=?,hoc_phi_da_nop=?,phien_ban_anh_xa=CASE WHEN ?<0 THEN N'tuition-full-sum-21-to-20-1' ELSE phien_ban_anh_xa END WHERE sinh_vien_id=? AND hoc_ky_id=?",due==null?null:new BigDecimal(due),new BigDecimal(paid),new BigDecimal(paid),f.a(),f.base().source());
  h.base.fund.save(f,h.base.fund.preview(f));
 }
 @ParameterizedTest @CsvSource({"10000000,6000000,15000000","10000000,0,15000000","10000000,-1000000,15000000","0,6000000,0","0.3333333334,6,1"})
 void distinctAmountsSurviveWorkerPublisherAndSelection(String due,String paid,String expected){h.base.fixture(f->{
  h.eligible(f);fees(f,due,paid);long id=h.enqueue(f);h.worker.tinh(h.worker.nhan(id).orElseThrow());
  var row=h.db().jdbc.queryForMap("SELECT hoc_phi,hoc_phi_da_nop,dinh_dang_ket_qua,so_tien_tu_dong,can_cu_tien_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.a());
  assertThat((BigDecimal)row.get("hoc_phi")).isEqualByComparingTo(due);assertThat((BigDecimal)row.get("hoc_phi_da_nop")).isEqualByComparingTo(paid);
  assertThat(row.get("dinh_dang_ket_qua")).isEqualTo(4);assertThat((BigDecimal)row.get("so_tien_tu_dong")).isEqualByComparingTo(expected);
  assertThat((String)row.get("can_cu_tien_json")).contains("TUITION_DUE");
  var list=h.read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null);
  assertThat(list.totalElements()).isEqualTo(2);assertThat(new BigDecimal(list.groups().getFirst().totalTuition())).isEqualByComparingTo(new BigDecimal(paid).add(new BigDecimal("200.3")));
  var selection=h.read().xemTruoc(f.round(),id,new KetQuaDtos.LuaChon(list.resultHash(),"all",List.of()));
  assertThat(new BigDecimal(selection.totalAmount())).isEqualByComparingTo(expected);
  assertThat(h.proofs().lanHoanTatMoiNhat(f.round())).isPresent();
 });}
 @Test void missingDueFailsBeforeAnyPublishAndNullAverageDoesNotNeedDue(){h.base.fixture(f->{h.eligible(f);fees(f,null,"6000000");long id=h.enqueue(f);var c=h.worker.nhan(id).orElseThrow();
  assertThatThrownBy(()->h.worker.tinh(c)).hasMessage("PREPARED_DATA_NOT_READY");assertThat(h.base.repo.doc(id).getCompletedAt()).isNull();
 });}
 @Test void dueChangesInvalidateNewRevisionButNeverLegacyRevisionOrFundAmounts(){h.base.fixture(f->{
  var source=h.base.fund.wiring.getBean(HocVuHocBongTheoKySource.class);var ids=List.of(f.group().a(),f.group().b());
  var old=source.doc(f.base().source(),ids).phienDuLieu();var oldPage=source.docTrang(f.base().source(),ids,0,200).duLieu().phienDuLieu();
  var fresh=source.docTrangHocPhiTach(f.base().source(),ids,0,200).duLieu().phienDuLieu();var quote=h.base.fund.preview(f);
  h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=12345 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  assertThat(source.doc(f.base().source(),ids).phienDuLieu()).isEqualTo(old);
  assertThat(source.docTrang(f.base().source(),ids,0,200).duLieu().phienDuLieu()).isEqualTo(oldPage);
  assertThat(source.docTrangHocPhiTach(f.base().source(),ids,0,200).duLieu().phienDuLieu()).isNotEqualTo(fresh);
  assertThat(h.base.fund.preview(f)).isEqualTo(quote);
 });}
 @Test void acceptedLegacyRunKeepsPaidFormulaWhenDueChangesAcrossCutover(){h.base.fixture(f->{
  h.eligible(f);fees(f,"10000000","6000000");
  var legacy=new HoanTatQuyTrinh(){public String phienBan(){return HoanTatLanXetService.LEGACY_VERSION;}public void hoanTat(long id,long generation,UUID owner){h.full.hoanTat(id,generation,owner);}};
  var service=h.base.service(List.of(legacy),h.base.fund.wiring.getBean(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class));
  var c=service.nguCanh(f.round());var command=new pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision());
  var ack=service.gui(f.round(),c.roundEtag(),command,f.base().actor(),h.base.principal);long id=Long.parseLong(ack.body().id());
  h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=123 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  h.worker.tinh(h.worker.nhan(id).orElseThrow());
  var row=h.db().jdbc.queryForMap("SELECT hoc_phi,dinh_dang_ket_qua,so_tien_tu_dong,can_cu_tien_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",id,f.a());
  assertThat(row.get("hoc_phi")).isNull();assertThat(row.get("dinh_dang_ket_qua")).isEqualTo(2);assertThat((BigDecimal)row.get("so_tien_tu_dong")).isEqualByComparingTo("9000000");
  assertThat((String)row.get("can_cu_tien_json")).contains("ACTUAL_PAID_TUITION");
  assertThat(service.gui(f.round(),c.roundEtag(),command,f.base().actor(),h.base.principal).replayed()).isTrue();
  assertThat(h.read().danhSach(f.round(),id,new int[]{0,20},null,null,null,null).totalElements()).isEqualTo(2);
 });}
 @Test void owedOnlyChangeAfterStagingPreventsPublish(){h.base.fixture(f->{
  h.eligible(f);fees(f,"10000000","6000000");long id=h.enqueue(f);var claim=h.stage(f,id);
  h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=1 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  assertThatThrownBy(()->h.full.hoanTat(id,claim.generation(),claim.owner())).hasMessage("PREPARED_DATA_CHANGED");
  assertThat(h.base.repo.doc(id).getResultHash()).isNull();
 });}
}
