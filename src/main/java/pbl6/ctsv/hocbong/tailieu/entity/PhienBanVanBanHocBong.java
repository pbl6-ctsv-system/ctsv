package pbl6.ctsv.hocbong.tailieu.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;
@Entity(name="PhienBanVanBanHocBong") @jakarta.persistence.Table(name="phien_ban_van_ban",schema="dbo")
public class PhienBanVanBanHocBong {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="van_ban_id",nullable=false) private Long vanBanId;
 @Column(name="so_phien_ban",nullable=false) private int soPhienBan;
 @Nationalized @Column(name="tieu_de_tai_thoi_diem_chot",length=512) private String tieuDe;
 @Column(name="tep_goc_id") private Long tepId;
 @Nationalized @Column(name="ma_tham_chieu_nghiep_vu",length=512) private String thamChieu;
 @Column(name="sha256_tap_du_lieu",length=64) private String bamDuLieu;
 @Nationalized @Column(name="trang_thai_noi_dung",length=2000) private String trangThai;
 @Column(name="nguoi_chot_id") private Long nguoiKhoaId;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="thoi_diem_chot",columnDefinition="datetimeoffset(7)") private OffsetDateTime khoaLuc;
 @Column(name="nguoi_tao_id") private Long nguoiTaoId;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="thoi_diem_tao",columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 public PhienBanVanBanHocBong(){}
 public Long getId(){return id;}
 public Long getVanBanId(){return vanBanId;}
 public void setVanBanId(Long value){vanBanId=value;}
 public int getSoPhienBan(){return soPhienBan;}
 public void setSoPhienBan(int value){soPhienBan=value;}
 public String getTieuDe(){return tieuDe;}
 public void setTieuDe(String value){tieuDe=value;}
 public Long getTepId(){return tepId;}
 public void setTepId(Long value){tepId=value;}
 public String getThamChieu(){return thamChieu;}
 public void setThamChieu(String value){thamChieu=value;}
 public String getBamDuLieu(){return bamDuLieu;}
 public void setBamDuLieu(String value){bamDuLieu=value;}
 public String getTrangThai(){return trangThai;}
 public void setTrangThai(String value){trangThai=value;}
 public Long getNguoiKhoaId(){return nguoiKhoaId;}
 public void setNguoiKhoaId(Long value){nguoiKhoaId=value;}
 public OffsetDateTime getKhoaLuc(){return khoaLuc;}
 public void setKhoaLuc(OffsetDateTime value){khoaLuc=value;}
 public Long getNguoiTaoId(){return nguoiTaoId;}
 public void setNguoiTaoId(Long value){nguoiTaoId=value;}
 public OffsetDateTime getTaoLuc(){return taoLuc;}
 public void setTaoLuc(OffsetDateTime value){taoLuc=value;}
}
