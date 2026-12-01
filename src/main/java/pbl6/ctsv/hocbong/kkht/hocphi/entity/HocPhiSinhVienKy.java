package pbl6.ctsv.hocbong.kkht.hocphi.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/** Immutable confirmed tuition version; physical identity is distinct from source identifiers. */
@Entity @Table(name="kkht_hoc_phi_sinh_vien_ky",schema="dbo")
public class HocPhiSinhVienKy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="sinh_vien_id",nullable=false) private Long sinhVienId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="phien",nullable=false) private Integer phien;
    @Column(name="hoc_phi_da_nop",nullable=false,precision=28,scale=10) private BigDecimal soTien;
    @Nationalized @Column(name="ma_nguon",nullable=false,length=128) private String nguon;
    @Nationalized @Column(name="ma_profile",nullable=false,length=128) private String profile;
    @Nationalized @Column(name="bam_can_cu",nullable=false,length=43) private String digest;
    @Nationalized @Column(name="nguon_json",nullable=false,columnDefinition="nvarchar(max)") private String nguonJson;
    @Column(name="lan_dong_bo_id",nullable=false) private Long lanDongBoId;
    @Column(name="xac_nhan_boi",nullable=false) private Long xacNhanBoi;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="xac_nhan_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime xacNhanLuc;
    public Long getId(){return id;}
    public Long getSinhVienId(){return sinhVienId;} public void setSinhVienId(Long v){sinhVienId=v;}
    public Long getHocKyId(){return hocKyId;} public void setHocKyId(Long v){hocKyId=v;}
    public Integer getPhien(){return phien;} public void setPhien(Integer v){phien=v;}
    public BigDecimal getSoTien(){return soTien;} public void setSoTien(BigDecimal v){soTien=v;}
    public String getNguon(){return nguon;} public void setNguon(String v){nguon=v;}
    public String getProfile(){return profile;} public void setProfile(String v){profile=v;}
    public String getDigest(){return digest;} public void setDigest(String v){digest=v;}
    public String getNguonJson(){return nguonJson;} public void setNguonJson(String v){nguonJson=v;}
    public Long getLanDongBoId(){return lanDongBoId;} public void setLanDongBoId(Long v){lanDongBoId=v;}
    public Long getXacNhanBoi(){return xacNhanBoi;} public void setXacNhanBoi(Long v){xacNhanBoi=v;}
    public OffsetDateTime getXacNhanLuc(){return xacNhanLuc;} public void setXacNhanLuc(OffsetDateTime v){xacNhanLuc=v;}
}
