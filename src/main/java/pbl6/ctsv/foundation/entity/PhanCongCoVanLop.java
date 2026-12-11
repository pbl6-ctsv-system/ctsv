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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/**
 * Foundation-owned mapping of dbo.phan_cong_co_van_lop (V1 + V83 SYNC-M1).
 * See docs/shared/persistence.md before adding writes.
 */
@Entity
@Table(name = "phan_cong_co_van_lop", schema = "dbo")
@DynamicInsert
@DynamicUpdate
public class PhanCongCoVanLop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "lop_id", nullable = true)
    private Long lopId;

    @Column(name = "can_bo_id", nullable = true)
    private Long canBoId;

    @Column(name = "hoc_ky_id", nullable = true)
    private Long hocKyId;

    @Nationalized
    @Column(name = "ngay_gan_nguon", nullable = true, length = 512)
    private String ngayGanNguon;

    @Nationalized
    @Column(name = "nguoi_gan_nguon", nullable = true, length = 512)
    private String nguoiGanNguon;

    @Nationalized
    @Column(name = "vai_tro_co_van", nullable = true, length = 128)
    private String vaiTroCoVan;

    @Column(name = "hieu_luc_tu", nullable = true)
    private LocalDate hieuLucTu;

    @Column(name = "hieu_luc_den", nullable = true)
    private LocalDate hieuLucDen;

    @Column(name = "he_thong_nguon_id", nullable = true)
    private Long heThongNguonId;

    @Nationalized
    @Column(name = "ma_dinh_danh_ben_ngoai", nullable = true, length = 128)
    private String maDinhDanhBenNgoai;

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

    @Nationalized
    @Column(name = "lop_id_goc_nguon", nullable = true, length = 512)
    private String lopIdGocNguon;

    @Nationalized
    @Column(name = "hoc_ky_id_goc_nguon", nullable = true, length = 512)
    private String hocKyIdGocNguon;

    @Nationalized
    @Column(name = "can_bo_id_goc_nguon", nullable = true, length = 512)
    private String canBoIdGocNguon;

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

    @Column(name = "can_bo_chu_nhiem_id", nullable = true)
    private Long canBoChuNhiemId;

    @Nationalized
    @Column(name = "can_bo_chu_nhiem_id_goc_nguon", nullable = true, length = 512)
    private String canBoChuNhiemIdGocNguon;

    @Column(name = "dang_hien_dien_nguon", nullable = false)
    private Boolean dangHienDienNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lop_id", insertable = false, updatable = false)
    private LopSinhHoat lop;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "can_bo_id", insertable = false, updatable = false)
    private CanBo canBo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hoc_ky_id", insertable = false, updatable = false)
    private HocKy hocKy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "he_thong_nguon_id", insertable = false, updatable = false)
    private HeThongNgoai heThongNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "can_bo_chu_nhiem_id", insertable = false, updatable = false)
    private CanBo canBoChuNhiem;

    public PhanCongCoVanLop() {}

    public Long getId() { return id; }
    public Long getLopId() { return lopId; }
    public void setLopId(Long value) { this.lopId = value; }
    public Long getCanBoId() { return canBoId; }
    public void setCanBoId(Long value) { this.canBoId = value; }
    public Long getHocKyId() { return hocKyId; }
    public void setHocKyId(Long value) { this.hocKyId = value; }
    public String getNgayGanNguon() { return ngayGanNguon; }
    public void setNgayGanNguon(String value) { this.ngayGanNguon = value; }
    public String getNguoiGanNguon() { return nguoiGanNguon; }
    public void setNguoiGanNguon(String value) { this.nguoiGanNguon = value; }
    public String getVaiTroCoVan() { return vaiTroCoVan; }
    public void setVaiTroCoVan(String value) { this.vaiTroCoVan = value; }
    public LocalDate getHieuLucTu() { return hieuLucTu; }
    public void setHieuLucTu(LocalDate value) { this.hieuLucTu = value; }
    public LocalDate getHieuLucDen() { return hieuLucDen; }
    public void setHieuLucDen(LocalDate value) { this.hieuLucDen = value; }
    public Long getHeThongNguonId() { return heThongNguonId; }
    public void setHeThongNguonId(Long value) { this.heThongNguonId = value; }
    public String getMaDinhDanhBenNgoai() { return maDinhDanhBenNgoai; }
    public void setMaDinhDanhBenNgoai(String value) { this.maDinhDanhBenNgoai = value; }
    public OffsetDateTime getThoiDiemCapNhatNguon() { return thoiDiemCapNhatNguon; }
    public void setThoiDiemCapNhatNguon(OffsetDateTime value) { this.thoiDiemCapNhatNguon = value; }
    public OffsetDateTime getThoiDiemDongBo() { return thoiDiemDongBo; }
    public void setThoiDiemDongBo(OffsetDateTime value) { this.thoiDiemDongBo = value; }
    public OffsetDateTime getThoiDiemTao() { return thoiDiemTao; }
    public void setThoiDiemTao(OffsetDateTime value) { this.thoiDiemTao = value; }
    public OffsetDateTime getThoiDiemCapNhat() { return thoiDiemCapNhat; }
    public void setThoiDiemCapNhat(OffsetDateTime value) { this.thoiDiemCapNhat = value; }
    public String getLopIdGocNguon() { return lopIdGocNguon; }
    public void setLopIdGocNguon(String value) { this.lopIdGocNguon = value; }
    public String getHocKyIdGocNguon() { return hocKyIdGocNguon; }
    public void setHocKyIdGocNguon(String value) { this.hocKyIdGocNguon = value; }
    public String getCanBoIdGocNguon() { return canBoIdGocNguon; }
    public void setCanBoIdGocNguon(String value) { this.canBoIdGocNguon = value; }
    public String getSha256BanGhiNguon() { return sha256BanGhiNguon; }
    public void setSha256BanGhiNguon(String value) { this.sha256BanGhiNguon = value; }
    public String getPhienBanAnhXa() { return phienBanAnhXa; }
    public void setPhienBanAnhXa(String value) { this.phienBanAnhXa = value; }
    public String getTrangThaiChuanHoa() { return trangThaiChuanHoa; }
    public void setTrangThaiChuanHoa(String value) { this.trangThaiChuanHoa = value; }
    public String getLoiChuanHoa() { return loiChuanHoa; }
    public void setLoiChuanHoa(String value) { this.loiChuanHoa = value; }
    public Long getCanBoChuNhiemId() { return canBoChuNhiemId; }
    public void setCanBoChuNhiemId(Long value) { this.canBoChuNhiemId = value; }
    public String getCanBoChuNhiemIdGocNguon() { return canBoChuNhiemIdGocNguon; }
    public void setCanBoChuNhiemIdGocNguon(String value) { this.canBoChuNhiemIdGocNguon = value; }
    public Boolean getDangHienDienNguon() { return dangHienDienNguon; }
    public void setDangHienDienNguon(Boolean value) { this.dangHienDienNguon = value; }
    public LopSinhHoat getLop() { return lop; }
    public CanBo getCanBo() { return canBo; }
    public HocKy getHocKy() { return hocKy; }
    public HeThongNgoai getHeThongNguon() { return heThongNguon; }
    public CanBo getCanBoChuNhiem() { return canBoChuNhiem; }
}
