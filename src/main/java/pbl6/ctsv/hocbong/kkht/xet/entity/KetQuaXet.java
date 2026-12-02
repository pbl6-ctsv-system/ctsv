package pbl6.ctsv.hocbong.kkht.xet.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Nationalized;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;

@Entity @Table(name="kkht_ket_qua_xet",schema="dbo") @Immutable
public class KetQuaXet {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="lan_xet_id",nullable=false) private long lanXetId;
 @Column(name="generation",nullable=false) private long generation;
 @Column(name="sinh_vien_id",nullable=false) private long sinhVienId;
 @Column(name="hoc_ky_id",nullable=false) private long hocKyId;
 @Column(name="khoa_hoc_id",nullable=false) private long khoaHocId;
 @Column(name="nganh_noi_bo_id",nullable=false) private long nganhNoiBoId;
 @Column(name="chuong_trinh_id",nullable=false) private long chuongTrinhId;
 @Column(name="phien_quy_id",nullable=false) private long phienQuyId;
 @Column(name="diem_tb_hoc_bong",precision=20,scale=10) private BigDecimal diemTrungBinh;
 @Column(name="diem_ren_luyen",precision=20,scale=10) private BigDecimal diemRenLuyen;
 @Column(name="hoc_phi_da_nop",nullable=false,precision=28,scale=10) private BigDecimal hocPhi;
 @Column(name="trang_thai",nullable=false,length=16) private String trangThai;
 @Nationalized @Column(name="ly_do",length=256) private String lyDo;
 @Nationalized @Column(name="can_cu_json",nullable=false,columnDefinition="nvarchar(max)") private String canCuJson;
 protected KetQuaXet() {}
 public KetQuaXet(long run,long gen,long term,long cohort,long major,long fund,DieuKienEngine.KetQua r,String basis){
  lanXetId=run;generation=gen;hocKyId=term;khoaHocId=cohort;nganhNoiBoId=major;phienQuyId=fund;
  var i=r.dauVao();sinhVienId=i.sinhVienId();chuongTrinhId=i.chuongTrinhId();diemTrungBinh=i.diemTrungBinh();diemRenLuyen=i.diemRenLuyen();hocPhi=i.hocPhi();
  trangThai=r.trangThai();lyDo=r.lyDo();canCuJson=basis;
 }
 public Long getId(){return id;}
}
