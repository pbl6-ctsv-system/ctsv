package pbl6.ctsv.hocbong.kkht.xet.entity;
import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Nationalized;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;
@Entity @Table(name="kkht_kiem_tra_dieu_kien",schema="dbo") @Immutable
public class KiemTraDieuKien {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="ket_qua_id",nullable=false) private long ketQuaId;
 @Column(name="ma_dieu_kien",nullable=false,length=40) private String ma;
 @Nationalized @Column(name="thuc_te",length=128) private String thucTe;
 @Nationalized @Column(name="nguong",length=128) private String nguong;
 @Column(name="ket_qua",nullable=false,length=20) private String ketQua;
 protected KiemTraDieuKien() {}
 public DieuKienEngine.KiemTra giaTri(){return new DieuKienEngine.KiemTra(ma,thucTe,nguong,ketQua);}
 public KiemTraDieuKien(long id,DieuKienEngine.KiemTra c){ketQuaId=id;ma=c.ma();thucTe=c.thucTe();nguong=c.nguong();ketQua=c.ketQua();}
}
