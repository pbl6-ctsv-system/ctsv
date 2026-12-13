package pbl6.ctsv.hocbong.kkht.hoidong.entity;
import jakarta.persistence.*;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Nationalized;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.Dong;

@Entity @Table(name="hb_ket_qua_cuoi",schema="dbo") @Immutable
public class KetQuaCuoiHoiDong {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="phien_id",nullable=false) private long phienId;
 @Column(name="ket_qua_kkht_id",nullable=false) private long ketQuaId;
 @Column(name="sinh_vien_id",nullable=false) private long sinhVienId;
 @Column(name="hoc_ky_id",nullable=false) private long hocKyId;
 @Column(name="quyet_dinh",nullable=false,length=16) private String quyetDinh;
 @Column(name="muc_hb_cuoi",nullable=false,precision=38,scale=0) private BigDecimal mucCuoi;
 @Nationalized @Column(name="ly_do",length=2000) private String lyDo;
 @Column(name="dang_hieu_luc",nullable=false,insertable=false,updatable=false) private boolean dangHieuLuc;
 protected KetQuaCuoiHoiDong(){}
 public KetQuaCuoiHoiDong(long revision,Dong value){phienId=revision;ketQuaId=value.resultId();sinhVienId=value.studentId();hocKyId=value.semesterId();quyetDinh=value.decision();mucCuoi=value.finalAmount();lyDo=value.reason();}
 public Long getId(){return id;}public long getPhienId(){return phienId;}public long getKetQuaId(){return ketQuaId;}public long getSinhVienId(){return sinhVienId;}public long getHocKyId(){return hocKyId;}public String getQuyetDinh(){return quyetDinh;}public BigDecimal getMucCuoi(){return mucCuoi;}public String getLyDo(){return lyDo;}
 public boolean isDangHieuLuc(){return dangHieuLuc;}
}
