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
@Table(name="kkht_snapshot_hoc_phan",schema="dbo")
public class SnapshotHocPhan {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id",nullable=false) private Long id;
    @Column(name="snapshot_id",nullable=false) private Long snapshotId;
    @Column(name="diem_ky_hoc_nguon_id",nullable=false) private Long diemNguonId;
    @Column(name="hoc_phan_id",nullable=false) private Long hocPhanId;
    @Column(name="hoc_phan_tuong_duong_id",nullable=true) private Long hocPhanTuongDuongId;
    @Nationalized @Column(name="ma_hp",nullable=true,length=128) private String maHp;
    @Nationalized @Column(name="ten_hp",nullable=true,length=512) private String tenHp;
    @Column(name="diem",nullable=true,precision=28,scale=10) private BigDecimal diem;
    @Nationalized @Column(name="hoc_lai_nguon",nullable=true,length=128) private String hocLaiNguon;
    @Nationalized @Column(name="nguon_json",nullable=false,columnDefinition="nvarchar(max)") private String nguonJson;
    public Long getId(){return id;}
    public Long getSnapshotId(){return snapshotId;}
    public void setSnapshotId(Long value){snapshotId=value;}
    public Long getDiemNguonId(){return diemNguonId;}
    public void setDiemNguonId(Long value){diemNguonId=value;}
    public Long getHocPhanId(){return hocPhanId;}
    public void setHocPhanId(Long value){hocPhanId=value;}
    public Long getHocPhanTuongDuongId(){return hocPhanTuongDuongId;}
    public void setHocPhanTuongDuongId(Long value){hocPhanTuongDuongId=value;}
    public String getMaHp(){return maHp;}
    public void setMaHp(String value){maHp=value;}
    public String getTenHp(){return tenHp;}
    public void setTenHp(String value){tenHp=value;}
    public BigDecimal getDiem(){return diem;}
    public void setDiem(BigDecimal value){diem=value;}
    public String getHocLaiNguon(){return hocLaiNguon;}
    public void setHocLaiNguon(String value){hocLaiNguon=value;}
    public String getNguonJson(){return nguonJson;}
    public void setNguonJson(String value){nguonJson=value;}
}
