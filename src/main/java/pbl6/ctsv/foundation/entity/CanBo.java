package pbl6.ctsv.foundation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.foundation.units.entity.DonVi;

/** Foundation-owned mapping of dbo.can_bo (V1 + V83 SYNC-M1). See docs/shared/persistence.md before adding writes. */
@Entity
@Table(name = "can_bo", schema = "dbo")
@DynamicInsert
@DynamicUpdate
public class CanBo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "nguoi_dung_id", nullable = true)
    private Long nguoiDungId;

    @Nationalized
    @Column(name = "ma_cb", nullable = false, length = 128)
    private String maCb;

    @Nationalized
    @Column(name = "ho_ten", nullable = true, length = 512)
    private String hoTen;

    @Nationalized
    @Column(name = "dia_chi_email", nullable = true, length = 254)
    private String diaChiEmail;

    @Nationalized
    @Column(name = "so_dien_thoai", nullable = true, length = 64)
    private String soDienThoai;

    @Column(name = "he_thong_nguon_id", nullable = true)
    private Long heThongNguonId;

    @Column(name = "la_giang_vien", nullable = true)
    private Boolean laGiangVien;

    @Nationalized
    @Column(name = "ma_gv", nullable = true, length = 128)
    private String maGv;

    @Nationalized
    @Column(name = "hoc_ham", nullable = true, length = 128)
    private String hocHam;

    @Nationalized
    @Column(name = "can_bo_ben_ngoai_id", nullable = true, length = 128)
    private String canBoBenNgoaiId;

    @Nationalized
    @Column(name = "ma_dinh_danh_ben_ngoai", nullable = true, length = 128)
    private String maDinhDanhBenNgoai;

    @Column(name = "dang_hien_dien_nguon", nullable = false)
    private Boolean dangHienDienNguon;

    @Column(name = "sha256_ban_ghi_nguon", nullable = true, length = 64)
    private String sha256BanGhiNguon;

    @Nationalized
    @Column(name = "phien_ban_anh_xa", nullable = true, length = 128)
    private String phienBanAnhXa;

    @Nationalized
    @Column(name = "trang_thai_chuan_hoa", nullable = true, length = 128)
    private String trangThaiChuanHoa;

    @Nationalized
    @Column(name = "loi_chuan_hoa", nullable = true, columnDefinition = "nvarchar(max)")
    private String loiChuanHoa;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "thoi_diem_cap_nhat_nguon", nullable = true, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime thoiDiemCapNhatNguon;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "thoi_diem_dong_bo", nullable = true, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime thoiDiemDongBo;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "thoi_diem_tao", nullable = true, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime thoiDiemTao;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "thoi_diem_cap_nhat", nullable = true, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime thoiDiemCapNhat;

    @Column(name = "don_vi_nguon_id", nullable = true)
    private Long donViNguonId;

    @Nationalized
    @Column(name = "don_vi_nguon_id_goc_nguon", nullable = true, length = 512)
    private String donViNguonIdGocNguon;

    @Nationalized
    @Column(name = "ma_chuc_vu_nguon", nullable = true, length = 512)
    private String maChucVuNguon;

    @Nationalized
    @Column(name = "huu_tri_nguon", nullable = true, length = 512)
    private String huuTriNguon;

    @Nationalized
    @Column(name = "het_hieu_luc_nguon", nullable = true, length = 512)
    private String hetHieuLucNguon;

    @Nationalized
    @Column(name = "thuoc_don_vi_nguon", nullable = true, length = 512)
    private String thuocDonViNguon;

    @Nationalized
    @Column(name = "ma_bo_phan_nguon", nullable = true, length = 512)
    private String maBoPhanNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nguoi_dung_id", insertable = false, updatable = false)
    private NguoiDung nguoiDung;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "he_thong_nguon_id", insertable = false, updatable = false)
    private HeThongNgoai heThongNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "don_vi_nguon_id", insertable = false, updatable = false)
    private DonVi donViNguon;

    public CanBo() {}

    public Long getId() { return id; }
    public Long getNguoiDungId() { return nguoiDungId; }
    public void setNguoiDungId(Long value) { this.nguoiDungId = value; }
    public String getMaCb() { return maCb; }
    public void setMaCb(String value) { this.maCb = value; }
    public String getHoTen() { return hoTen; }
    public void setHoTen(String value) { this.hoTen = value; }
    public String getDiaChiEmail() { return diaChiEmail; }
    public void setDiaChiEmail(String value) { this.diaChiEmail = value; }
    public String getSoDienThoai() { return soDienThoai; }
    public void setSoDienThoai(String value) { this.soDienThoai = value; }
    public Long getHeThongNguonId() { return heThongNguonId; }
    public void setHeThongNguonId(Long value) { this.heThongNguonId = value; }
    public Boolean getLaGiangVien() { return laGiangVien; }
    public void setLaGiangVien(Boolean value) { this.laGiangVien = value; }
    public String getMaGv() { return maGv; }
    public void setMaGv(String value) { this.maGv = value; }
    public String getHocHam() { return hocHam; }
    public void setHocHam(String value) { this.hocHam = value; }
    public String getCanBoBenNgoaiId() { return canBoBenNgoaiId; }
    public void setCanBoBenNgoaiId(String value) { this.canBoBenNgoaiId = value; }
    public String getMaDinhDanhBenNgoai() { return maDinhDanhBenNgoai; }
    public void setMaDinhDanhBenNgoai(String value) { this.maDinhDanhBenNgoai = value; }
    public Boolean getDangHienDienNguon() { return dangHienDienNguon; }
    public void setDangHienDienNguon(Boolean value) { this.dangHienDienNguon = value; }
    public String getSha256BanGhiNguon() { return sha256BanGhiNguon; }
    public void setSha256BanGhiNguon(String value) { this.sha256BanGhiNguon = value; }
    public String getPhienBanAnhXa() { return phienBanAnhXa; }
    public void setPhienBanAnhXa(String value) { this.phienBanAnhXa = value; }
    public String getTrangThaiChuanHoa() { return trangThaiChuanHoa; }
    public void setTrangThaiChuanHoa(String value) { this.trangThaiChuanHoa = value; }
    public String getLoiChuanHoa() { return loiChuanHoa; }
    public void setLoiChuanHoa(String value) { this.loiChuanHoa = value; }
    public OffsetDateTime getThoiDiemCapNhatNguon() { return thoiDiemCapNhatNguon; }
    public void setThoiDiemCapNhatNguon(OffsetDateTime value) { this.thoiDiemCapNhatNguon = value; }
    public OffsetDateTime getThoiDiemDongBo() { return thoiDiemDongBo; }
    public void setThoiDiemDongBo(OffsetDateTime value) { this.thoiDiemDongBo = value; }
    public OffsetDateTime getThoiDiemTao() { return thoiDiemTao; }
    public void setThoiDiemTao(OffsetDateTime value) { this.thoiDiemTao = value; }
    public OffsetDateTime getThoiDiemCapNhat() { return thoiDiemCapNhat; }
    public void setThoiDiemCapNhat(OffsetDateTime value) { this.thoiDiemCapNhat = value; }
    public Long getDonViNguonId() { return donViNguonId; }
    public void setDonViNguonId(Long value) { this.donViNguonId = value; }
    public String getDonViNguonIdGocNguon() { return donViNguonIdGocNguon; }
    public void setDonViNguonIdGocNguon(String value) { this.donViNguonIdGocNguon = value; }
    public String getMaChucVuNguon() { return maChucVuNguon; }
    public void setMaChucVuNguon(String value) { this.maChucVuNguon = value; }
    public String getHuuTriNguon() { return huuTriNguon; }
    public void setHuuTriNguon(String value) { this.huuTriNguon = value; }
    public String getHetHieuLucNguon() { return hetHieuLucNguon; }
    public void setHetHieuLucNguon(String value) { this.hetHieuLucNguon = value; }
    public String getThuocDonViNguon() { return thuocDonViNguon; }
    public void setThuocDonViNguon(String value) { this.thuocDonViNguon = value; }
    public String getMaBoPhanNguon() { return maBoPhanNguon; }
    public void setMaBoPhanNguon(String value) { this.maBoPhanNguon = value; }
    public NguoiDung getNguoiDung() { return nguoiDung; }
    public HeThongNgoai getHeThongNguon() { return heThongNguon; }
    public DonVi getDonViNguon() { return donViNguon; }
}
