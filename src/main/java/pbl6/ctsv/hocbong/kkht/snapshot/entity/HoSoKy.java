package pbl6.ctsv.hocbong.kkht.snapshot.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** HB-owned storage; scalar foreign keys, never an HTTP representation. */
@Entity
@Table(name="kkht_ho_so_ky",schema="dbo")
public class HoSoKy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id",nullable=false) private Long id;
    @Column(name="sinh_vien_id",nullable=false) private Long sinhVienId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="du_dieu_kien_tot_nghiep",nullable=true) private Boolean duDieuKienTotNghiep;
    @Nationalized @Column(name="nguon_tot_nghiep",nullable=true,length=512) private String nguonTotNghiep;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="moc_tot_nghiep",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime mocTotNghiep;
    public Long getId(){return id;}
    public Long getSinhVienId(){return sinhVienId;}
    public void setSinhVienId(Long value){sinhVienId=value;}
    public Long getHocKyId(){return hocKyId;}
    public void setHocKyId(Long value){hocKyId=value;}
    public Boolean getDuDieuKienTotNghiep(){return duDieuKienTotNghiep;}
    public void setDuDieuKienTotNghiep(Boolean value){duDieuKienTotNghiep=value;}
    public String getNguonTotNghiep(){return nguonTotNghiep;}
    public void setNguonTotNghiep(String value){nguonTotNghiep=value;}
    public OffsetDateTime getMocTotNghiep(){return mocTotNghiep;}
    public void setMocTotNghiep(OffsetDateTime value){mocTotNghiep=value;}
}
