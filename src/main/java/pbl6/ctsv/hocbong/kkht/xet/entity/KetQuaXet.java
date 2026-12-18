package pbl6.ctsv.hocbong.kkht.xet.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Nationalized;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;
import pbl6.ctsv.hocbong.kkht.xet.service.TienHocBong;

@Entity @Table(name="kkht_ket_qua_xet",schema="dbo") @Immutable
public class KetQuaXet {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="lan_xet_id",nullable=false) private long lanXetId;
 @Column(name="generation",nullable=false) private long generation;
 @Column(name="sinh_vien_id",nullable=false) private long sinhVienId;
 @Column(name="hoc_ky_id",nullable=false) private long hocKyId;
 @Column(name="khoa_hoc_id",nullable=false) private long khoaHocId;
 @Column(name="nhom_ctdt_id",nullable=false) private long nhomCtdtId;
 @Column(name="chuong_trinh_id",nullable=false) private long chuongTrinhId;
 @Column(name="phien_quy_id",nullable=false) private long phienQuyId;
 @Column(name="diem_tb_hoc_bong",precision=20,scale=10) private BigDecimal diemTrungBinh;
 @Column(name="diem_ren_luyen",precision=20,scale=10) private BigDecimal diemRenLuyen;
 @Column(name="hoc_phi_da_nop",nullable=false,precision=28,scale=10) private BigDecimal hocPhi;
 @Column(name="hoc_phi",precision=28,scale=10) private BigDecimal hocPhiPhaiNop;
 @Column(name="trang_thai",nullable=false,length=16) private String trangThai;
 @Nationalized @Column(name="ly_do",length=256) private String lyDo;
 @Nationalized @Column(name="can_cu_json",nullable=false,columnDefinition="nvarchar(max)") private String canCuJson;
 @Column(name="dinh_dang_ket_qua",nullable=false) private int dinhDangKetQua=1;
 @Column(name="ket_qua_dieu_kien",length=16) private String ketQuaDieuKien;
 @Column(name="loai_hoc_bong",length=1) private String loaiHocBong;
 @Column(name="he_so_hoc_phi",precision=19,scale=4) private BigDecimal heSoHocPhi;
 @Column(name="so_tien_chua_lam_tron",length=80) private String soTienChuaLamTron;
 @Column(name="so_tien_tu_dong",precision=38,scale=0) private BigDecimal soTienTuDong;
 @Nationalized @Column(name="phan_loai_json",columnDefinition="nvarchar(max)") private String phanLoaiJson;
 @Nationalized @Column(name="can_cu_tien_json",columnDefinition="nvarchar(max)") private String canCuTienJson;
 protected KetQuaXet() {}
 public KetQuaXet(long run,long gen,long term,long cohort,long major,long fund,DieuKienEngine.KetQua r,String basis){
  lanXetId=run;generation=gen;hocKyId=term;khoaHocId=cohort;nhomCtdtId=major;phienQuyId=fund;
  var i=r.dauVao();sinhVienId=i.sinhVienId();chuongTrinhId=i.chuongTrinhId();diemTrungBinh=i.diemTrungBinh();diemRenLuyen=i.diemRenLuyen();hocPhi=i.hocPhi();hocPhiPhaiNop=i.tachHocPhi()?i.hocPhiPhaiNop():null;
  trangThai=r.trangThai();lyDo=r.lyDo();canCuJson=basis;
 }
 public Long getId(){return id;}
 public long getLanXetId(){return lanXetId;} public long getGeneration(){return generation;}
 public long getSinhVienId(){return sinhVienId;} public long getHocKyId(){return hocKyId;}
 public long getKhoaHocId(){return khoaHocId;} public long getNhomCtdtId(){return nhomCtdtId;}
 public long getChuongTrinhId(){return chuongTrinhId;} public long getPhienQuyId(){return phienQuyId;}
 public BigDecimal getDiemTrungBinh(){return diemTrungBinh;} public BigDecimal getDiemRenLuyen(){return diemRenLuyen;}
 /** Historical getter remains actual paid tuition. */
 public BigDecimal getHocPhi(){return hocPhi;} public BigDecimal getHocPhiPhaiNop(){return hocPhiPhaiNop;} public String getTrangThai(){return trangThai;} public String getLyDo(){return lyDo;}
 public String getCanCuJson(){return canCuJson;} public int getDinhDangKetQua(){return dinhDangKetQua;}
 public String getKetQuaDieuKien(){return ketQuaDieuKien;} public String getLoaiHocBong(){return loaiHocBong;}
 public BigDecimal getHeSoHocPhi(){return heSoHocPhi;} public String getSoTienChuaLamTron(){return soTienChuaLamTron;}
 public BigDecimal getSoTienTuDong(){return soTienTuDong;} public String getPhanLoaiJson(){return phanLoaiJson;} public String getCanCuTienJson(){return canCuTienJson;}
 public KetQuaXet(long run,long gen,long term,long cohort,long major,long fund,TienHocBong.KetQua amount,String sourceBasis,String classificationTrace,String moneyBasis){
  this(run,gen,term,cohort,major,fund,amount.phanLoai().dieuKien(),sourceBasis);
  var classification=amount.phanLoai();dinhDangKetQua=classification.dieuKien().dauVao().hocPhiTuyChon()?5:classification.dieuKien().dauVao().thucNopCoDau()?4:classification.dieuKien().dauVao().tachHocPhi()?3:2;ketQuaDieuKien=classification.dieuKien().trangThai();trangThai=classification.trangThai();lyDo=classification.lyDo();
  loaiHocBong=classification.loai();heSoHocPhi=classification.heSo();soTienChuaLamTron=TienHocBong.canonical(amount.chuaLamTron());soTienTuDong=amount.tuDong();phanLoaiJson=classificationTrace;canCuTienJson=moneyBasis;
 }
 public KetQuaXet(long run,long gen,long term,long cohort,long group,long fund,TienHocBong.KetQua amount,String sourceBasis,String classificationTrace,String moneyBasis,boolean warnings){
  this(run,gen,term,cohort,group,fund,amount,sourceBasis,classificationTrace,moneyBasis);if(warnings)dinhDangKetQua=6;
 }
}
