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
@Table(name="kkht_snapshot_sinh_vien",schema="dbo")
public class SnapshotSinhVien {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id",nullable=false) private Long id;
    @Column(name="lan_dong_bo_id",nullable=false) private Long lanDongBoId;
    @Column(name="ho_so_ky_id",nullable=false) private Long hoSoKyId;
    @Column(name="sinh_vien_id",nullable=false) private Long sinhVienId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="chuong_trinh_dao_tao_id",nullable=false) private Long chuongTrinhId;
    @Column(name="nganh_quoc_gia_id",nullable=false) private Long nganhQuocGiaId;
    @Nationalized @Column(name="mssv",nullable=true,length=128) private String mssv;
    @Nationalized @Column(name="ho_ten",nullable=true,length=512) private String hoTen;
    @Nationalized @Column(name="loai_ctdt",nullable=true,length=128) private String loaiCtdt;
    @Column(name="diem_tb_hb",nullable=true,precision=20,scale=10) private BigDecimal diemTbHb;
    @Column(name="drl",nullable=true,precision=20,scale=10) private BigDecimal drl;
    @Column(name="du_dieu_kien_tot_nghiep",nullable=true) private Boolean duDieuKienTotNghiep;
    @Nationalized @Column(name="ly_do_khong_xet",nullable=true,length=128) private String lyDoKhongXet;
    @Nationalized @Column(name="nguon_json",nullable=false,columnDefinition="nvarchar(max)") private String nguonJson;
    @Column(name="snapshot_hoc_vu_sv_id") private Long academicSnapshotId;
    public Long getAcademicSnapshotId(){return academicSnapshotId;}
    public void setAcademicSnapshotId(Long value){academicSnapshotId=value;}
    @Column(name="hoc_phi_phien_id") private Long hocPhiPhienId;
    public Long getHocPhiPhienId(){return hocPhiPhienId;}
    public void setHocPhiPhienId(Long value){hocPhiPhienId=value;}
    @Column(name="hoc_phi_da_nop",precision=28,scale=10) private BigDecimal hocPhiDaNop;
    public BigDecimal getHocPhiDaNop(){return hocPhiDaNop;}
    public void setHocPhiDaNop(BigDecimal value){hocPhiDaNop=value;}
    @Nationalized @Column(name="nguon_hoc_phi",length=128) private String nguonHocPhi;
    public String getNguonHocPhi(){return nguonHocPhi;}
    public void setNguonHocPhi(String value){nguonHocPhi=value;}
    public Long getId(){return id;}
    public Long getLanDongBoId(){return lanDongBoId;}
    public void setLanDongBoId(Long value){lanDongBoId=value;}
    public Long getHoSoKyId(){return hoSoKyId;}
    public void setHoSoKyId(Long value){hoSoKyId=value;}
    public Long getSinhVienId(){return sinhVienId;}
    public void setSinhVienId(Long value){sinhVienId=value;}
    public Long getHocKyId(){return hocKyId;}
    public void setHocKyId(Long value){hocKyId=value;}
    public Long getChuongTrinhId(){return chuongTrinhId;}
    public void setChuongTrinhId(Long value){chuongTrinhId=value;}
    public Long getNganhQuocGiaId(){return nganhQuocGiaId;}
    public void setNganhQuocGiaId(Long value){nganhQuocGiaId=value;}
    public String getMssv(){return mssv;}
    public void setMssv(String value){mssv=value;}
    public String getHoTen(){return hoTen;}
    public void setHoTen(String value){hoTen=value;}
    public String getLoaiCtdt(){return loaiCtdt;}
    public void setLoaiCtdt(String value){loaiCtdt=value;}
    public BigDecimal getDiemTbHb(){return diemTbHb;}
    public void setDiemTbHb(BigDecimal value){diemTbHb=value;}
    public BigDecimal getDrl(){return drl;}
    public void setDrl(BigDecimal value){drl=value;}
    public Boolean getDuDieuKienTotNghiep(){return duDieuKienTotNghiep;}
    public void setDuDieuKienTotNghiep(Boolean value){duDieuKienTotNghiep=value;}
    public String getLyDoKhongXet(){return lyDoKhongXet;}
    public void setLyDoKhongXet(String value){lyDoKhongXet=value;}
    public String getNguonJson(){return nguonJson;}
    public void setNguonJson(String value){nguonJson=value;}
}
