package pbl6.ctsv.foundation.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/** Foundation semester tuition aggregate (paid and due). No HB version or Excel provenance. */
@Entity(name="FoundationHocPhiSinhVienKy")
@Table(name="hoc_phi_sinh_vien_ky",schema="dbo")
@DynamicInsert @DynamicUpdate
public class HocPhiSinhVienKy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id",nullable=false) private Long id;
    @Column(name="sinh_vien_id",nullable=false) private Long sinhVienId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="hoc_phi_da_nop",nullable=false,precision=28,scale=10) private BigDecimal hocPhiDaNop;
    @Column(name="hoc_phi",precision=28,scale=10) private BigDecimal hocPhi;
    @Nationalized
    @Column(name="hoc_ky_ma_goc_nguon",nullable=false,length=4) private String hocKyMaGocNguon;
    @Nationalized
    @Column(name="ma_ho_so_goc_nguon",nullable=false,length=128) private String maHoSoGocNguon;
    @Column(name="he_thong_nguon_id",nullable=false) private Long heThongNguonId;
    @Nationalized
    @Column(name="ma_dinh_danh_ben_ngoai",nullable=false,length=128) private String maDinhDanhBenNgoai;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name="thoi_diem_cap_nhat_nguon",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime thoiDiemCapNhatNguon;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name="thoi_diem_dong_bo",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime thoiDiemDongBo;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name="thoi_diem_tao",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime thoiDiemTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name="thoi_diem_cap_nhat",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime thoiDiemCapNhat;
    @Column(name="sha256_ban_ghi_nguon",nullable=false,columnDefinition="char(64)",length=64) private String sha256BanGhiNguon;
    @Nationalized
    @Column(name="phien_ban_anh_xa",nullable=false,length=128) private String phienBanAnhXa;
    @Nationalized
    @Column(name="trang_thai_chuan_hoa",nullable=false,length=128) private String trangThaiChuanHoa;
    @Nationalized
    @Column(name="loi_chuan_hoa",nullable=true,columnDefinition="nvarchar(max)") private String loiChuanHoa;
    @Column(name="dang_hien_dien_nguon",nullable=false) private Boolean dangHienDienNguon;
    public Long getSinhVienId(){return sinhVienId;}
    public void setSinhVienId(Long value){sinhVienId=value;}
    public Long getHocKyId(){return hocKyId;}
    public void setHocKyId(Long value){hocKyId=value;}
    public BigDecimal getHocPhiDaNop(){return hocPhiDaNop;}
    public BigDecimal getHocPhi(){return hocPhi;}
    public void setHocPhi(BigDecimal value){hocPhi=value;}
    public void setHocPhiDaNop(BigDecimal value){hocPhiDaNop=value;}
    public String getHocKyMaGocNguon(){return hocKyMaGocNguon;}
    public void setHocKyMaGocNguon(String value){hocKyMaGocNguon=value;}
    public String getMaHoSoGocNguon(){return maHoSoGocNguon;}
    public void setMaHoSoGocNguon(String value){maHoSoGocNguon=value;}
    public Long getHeThongNguonId(){return heThongNguonId;}
    public void setHeThongNguonId(Long value){heThongNguonId=value;}
    public String getMaDinhDanhBenNgoai(){return maDinhDanhBenNgoai;}
    public void setMaDinhDanhBenNgoai(String value){maDinhDanhBenNgoai=value;}
    public OffsetDateTime getThoiDiemCapNhatNguon(){return thoiDiemCapNhatNguon;}
    public void setThoiDiemCapNhatNguon(OffsetDateTime value){thoiDiemCapNhatNguon=value;}
    public OffsetDateTime getThoiDiemDongBo(){return thoiDiemDongBo;}
    public void setThoiDiemDongBo(OffsetDateTime value){thoiDiemDongBo=value;}
    public OffsetDateTime getThoiDiemTao(){return thoiDiemTao;}
    public void setThoiDiemTao(OffsetDateTime value){thoiDiemTao=value;}
    public OffsetDateTime getThoiDiemCapNhat(){return thoiDiemCapNhat;}
    public void setThoiDiemCapNhat(OffsetDateTime value){thoiDiemCapNhat=value;}
    public String getSha256BanGhiNguon(){return sha256BanGhiNguon;}
    public void setSha256BanGhiNguon(String value){sha256BanGhiNguon=value;}
    public String getPhienBanAnhXa(){return phienBanAnhXa;}
    public void setPhienBanAnhXa(String value){phienBanAnhXa=value;}
    public String getTrangThaiChuanHoa(){return trangThaiChuanHoa;}
    public void setTrangThaiChuanHoa(String value){trangThaiChuanHoa=value;}
    public String getLoiChuanHoa(){return loiChuanHoa;}
    public void setLoiChuanHoa(String value){loiChuanHoa=value;}
    public Boolean getDangHienDienNguon(){return dangHienDienNguon;}
    public void setDangHienDienNguon(Boolean value){dangHienDienNguon=value;}
    public Long getId(){return id;}
}
