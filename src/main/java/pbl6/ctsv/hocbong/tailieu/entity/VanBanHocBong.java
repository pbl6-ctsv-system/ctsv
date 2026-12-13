package pbl6.ctsv.hocbong.tailieu.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;
@Entity(name="VanBanHocBong") @jakarta.persistence.Table(name="van_ban",schema="dbo")
public class VanBanHocBong {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @JdbcTypeCode(SqlTypes.UUID) @Column(name="ma_van_ban",nullable=false,columnDefinition="uniqueidentifier") private UUID maVanBan;
 @Nationalized @Column(name="ma_phan_he",length=128) private String maPhanHe;
 @Nationalized @Column(name="loai_van_ban",length=128) private String loaiVanBan;
 @Nationalized @Column(name="tieu_de",length=512) private String tieuDe;
 @Column(name="nguoi_tao_id") private Long nguoiTaoId;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="thoi_diem_tao",columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="thoi_diem_cap_nhat",columnDefinition="datetimeoffset(7)") private OffsetDateTime capNhatLuc;
 public VanBanHocBong(){}
 public Long getId(){return id;}
 public UUID getMaVanBan(){return maVanBan;}
 public void setMaVanBan(UUID value){maVanBan=value;}
 public String getMaPhanHe(){return maPhanHe;}
 public void setMaPhanHe(String value){maPhanHe=value;}
 public String getLoaiVanBan(){return loaiVanBan;}
 public void setLoaiVanBan(String value){loaiVanBan=value;}
 public String getTieuDe(){return tieuDe;}
 public void setTieuDe(String value){tieuDe=value;}
 public Long getNguoiTaoId(){return nguoiTaoId;}
 public void setNguoiTaoId(Long value){nguoiTaoId=value;}
 public OffsetDateTime getTaoLuc(){return taoLuc;}
 public void setTaoLuc(OffsetDateTime value){taoLuc=value;}
 public OffsetDateTime getCapNhatLuc(){return capNhatLuc;}
 public void setCapNhatLuc(OffsetDateTime value){capNhatLuc=value;}
}
