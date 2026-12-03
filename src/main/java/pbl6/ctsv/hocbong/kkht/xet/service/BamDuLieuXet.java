package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.security.MessageDigest;
/** Canonical numeric values bind output facts to the accepted source without retaining raw pages. */
public final class BamDuLieuXet {
 public static String hash(ObjectMapper json,Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
 public static String dauVao(ObjectMapper json,DieuKienEngine.DauVao input){return hash(json,Arrays.asList("hocbong:used-values:1",input.sinhVienId(),input.chuongTrinhId(),TienHocBong.canonical(input.diemTrungBinh()),TienHocBong.canonical(input.diemRenLuyen()),input.duDieuKienTotNghiep(),input.loaiChuongTrinh(),TienHocBong.canonical(input.hocPhi()),input.hocPhan().stream().sorted(Comparator.comparingLong(DieuKienEngine.HocPhan::id)).map(c->Arrays.asList(c.id(),TienHocBong.canonical(c.diem()),c.hocLaiNguon())).toList()));}
 private BamDuLieuXet() {}
}
