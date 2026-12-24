package pbl6.ctsv.shcn.dotsinhhoat;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** CV03 SQL/HTTPS gate. NOT RUN until an owner-authorized, pre-migrated V122 test DB exists. */
class DotHttpIT extends RoundHttpSupport {
 @Test void prerequisiteCoverageDefaultsAndDuplicateSemester()throws Exception{
  var f=roundFixture(false);error(callPath("POST","/api/shcn/dot-sinh-hoat",cv,f.input()),409,"SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC");
  jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CO_HIEU_LUC',ma_nguoi_xac_nhan=?,ngay_xac_nhan=SYSUTCDATETIME(),ma_ho_so_tai_lieu=?,ngay_co_hieu_luc=SYSUTCDATETIME() WHERE id=?",pp.account().toString(),UUID.randomUUID().toString(),f.assignment());
  var root=createRound(f);long id=root.path("id").asLong();assertThat(root.path("maDanhSachPhanCongTongHop").asLong()).isEqualTo(f.assignment());assertThat(root.path("tongSoLop").asInt()).isEqualTo(1);assertThat(root.path("mauBienBanHopLe").asBoolean()).isTrue();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND ma_lop=? AND ma_giao_vien=? AND ma_khoa=? AND trang_thai_xep_lich='CHUA_XEP_LICH'",Integer.class,id,L2,GV,B)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_muc_bien_ban u JOIN shcn.shcn_mau_bien_ban m ON m.id=u.ma_mau WHERE m.ma_dot=? AND m.trang_thai='NHAP'",Integer.class,id)).isEqualTo(5);
  error(callPath("POST","/api/shcn/dot-sinh-hoat",cv,f.input()),409,"SHCN_DOT_DANG_MO_DA_TON_TAI");
  var filtered=ok(callPath("GET","/api/shcn/dot-sinh-hoat?maHocKy="+f.semester()+"&maKhoa="+B,cv,null),200);assertThat(filtered.path("totalElements").asInt()).isEqualTo(1);
  assertThat(ok(callPath("GET","/api/shcn/dot-sinh-hoat?maHocKy="+f.semester()+"&maKhoa="+A,cv,null),200).path("totalElements").asInt()).isZero();
 }
 @Test void concurrentCreationHasExactlyOneWinner()throws Exception{
  var f=roundFixture(true);try(var pool=Executors.newFixedThreadPool(2)){var a=pool.submit(()->callPath("POST","/api/shcn/dot-sinh-hoat",cv,f.input()));var b=pool.submit(()->callPath("POST","/api/shcn/dot-sinh-hoat",cv,f.input()));assertThat(List.of(a.get(40,TimeUnit.SECONDS).status(),b.get(40,TimeUnit.SECONDS).status())).containsExactlyInAnyOrder(201,409);}
  assertThat(count("shcn.shcn_dot_sinh_hoat","ma_hoc_ky=?",f.semester())).isEqualTo(1);
 }
 @Test void patchKeepsValidScheduleResetsModeAndGuardsRunningState()throws Exception{
  var f=roundFixture(true);var root=createRound(f);long id=root.path("id").asLong();
  jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET ngay_hop='2026-12-15',tiet_dau=11,tiet_cuoi=12,trang_thai_xep_lich='DA_XEP_LICH' WHERE ma_dot=?",id);
  var same=command(root);same.set("doiTuongApDung",f.input().path("doiTuongApDung"));root=ok(callPath("PATCH",roundPath(root),cv,same),200);assertThat(root.path("soLopDaXepLich").asInt()).isEqualTo(1);
  var changed=f.input().path("doiTuongApDung").deepCopy();((ObjectNode)changed.get(0)).put("hinhThuc","OFFLINE");var patch=command(root);patch.set("doiTuongApDung",changed);root=ok(callPath("PATCH",roundPath(root),cv,patch),200);
  assertThat(root.path("soLopDaXepLich").asInt()).isZero();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND trang_thai_xep_lich='CHUA_XEP_LICH' AND ngay_hop IS NULL AND tiet_dau IS NULL AND ma_phong IS NULL AND ma_dat_phong IS NULL",Integer.class,id)).isEqualTo(1);
  jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='DANG_XEP_LICH' WHERE ma_dot=?",id);error(callPath("PATCH",roundPath(root),cv,command(root).put("tenDot","Đổi tên")),409,"SHCN_DANG_XEP_LICH");error(callPath("DELETE",roundPath(root),cv,command(root)),409,"SHCN_DANG_XEP_LICH");
 }
 @Test void deletionIsAtomicAllowsRecreationAndRejectsReturnedRound()throws Exception{
  var f=roundFixture(true);var root=createRound(f);long id=root.path("id").asLong();
  assertThatThrownBy(()->jdbc.update("DELETE FROM shcn.shcn_muc_bien_ban WHERE ma_muc='DIEM_DANH' AND ma_mau IN(SELECT id FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?)",id)).hasMessageContaining("51804");
  FAIL_AUDIT.set(true);ok(callPath("DELETE",roundPath(root),cv,command(root)),500);assertThat(count("shcn.shcn_dot_sinh_hoat","id=?",id)).isEqualTo(1);assertThat(count("shcn.shcn_mau_bien_ban","ma_dot=?",id)).isEqualTo(1);assertThat(count("shcn.shcn_lich_hop_lop","ma_dot=?",id)).isEqualTo(1);
  ok(callPath("DELETE",roundPath(root),cv,command(root)),204);for(String table:List.of("shcn.shcn_mau_bien_ban","shcn.shcn_doi_tuong_ap_dung","shcn.shcn_lich_hop_lop"))assertThat(count(table,"ma_dot=?",id)).isZero();
  root=createRound(f);jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='BI_TRA_LAI' WHERE id=?",root.path("id").asLong());root=ok(callPath("GET",roundPath(root),cv,null),200);error(callPath("DELETE",roundPath(root),cv,command(root)),409,"SHCN_KHONG_THE_XOA_DOT");
  long returned=root.path("id").asLong();assertThatThrownBy(()->jdbc.update("DELETE FROM shcn.shcn_dot_sinh_hoat WHERE id=?",returned)).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void readOnlyAndUnrelatedRolesCannotWrite()throws Exception{
  var root=createRound(roundFixture(true));error(callPath("GET",roundPath(root),pp,null),404,"NOT_FOUND");
  var list=ok(callPath("GET","/api/shcn/dot-sinh-hoat?maHocKy="+root.path("maHocKy").asText(),pp,null),200);
  assertThat(list.path("totalElements").asInt()).isZero();
  jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='BI_TRA_LAI' WHERE id=?",root.path("id").asLong());
  var summary=ok(callPath("GET",roundPath(root),pp,null),200);
  assertThat(summary.has("doiTuongApDung")).isFalse();
  assertThat(summary.path("tacVu").path("thongBao").asBoolean()).isTrue();
  for(String method:List.of("PATCH","DELETE"))error(callPath(method,roundPath(root),pp,command(root).put("tenDot","Tên mới")),403,"PERMISSION_DENIED");
  for(var actor:List.of(head,lecturer,bgh,mghp,admin))error(callPath("GET",roundPath(root),actor,null),403,"PERMISSION_DENIED");
 }
}
