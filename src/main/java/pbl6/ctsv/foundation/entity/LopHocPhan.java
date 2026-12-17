package pbl6.ctsv.foundation.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/** Foundation-owned mapping of dbo.lop_hoc_phan (CT-26 resource #27 course-sections). See docs/shared/persistence.md before adding writes. */
@Entity(name = "FoundationLopHocPhan")
@Table(name = "lop_hoc_phan", schema = "dbo")
@DynamicInsert
@DynamicUpdate
public class LopHocPhan {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "he_thong_nguon_id", nullable = false)
    private Long heThongNguonId;

    @Nationalized
    @Column(name = "ma_dinh_danh_ben_ngoai", nullable = false, length = 128)
    private String maDinhDanhBenNgoai;

    @Column(name = "ma_lop_hoc_phan", nullable = false, length = 128)
    private String maLopHocPhan;

    @Nationalized
    @Column(name = "ten_lop_hoc_phan", nullable = true, length = 300)
    private String tenLopHocPhan;

    @Column(name = "hoc_ky_id", nullable = false)
    private Long hocKyId;

    @Nationalized
    @Column(name = "hoc_ky_id_goc_nguon", nullable = true, length = 512)
    private String hocKyIdGocNguon;

    @Column(name = "can_bo_id", nullable = true)
    private Long canBoId;

    @Nationalized
    @Column(name = "can_bo_id_goc_nguon", nullable = true, length = 512)
    private String canBoIdGocNguon;

    @Column(name = "hoc_phan_id", nullable = true)
    private Long hocPhanId;

    @Nationalized
    @Column(name = "hoc_phan_id_goc_nguon", nullable = true, length = 512)
    private String hocPhanIdGocNguon;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat_nguon", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhatNguon;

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

    @Column(name = "dang_hien_dien_nguon", nullable = false)
    private Boolean dangHienDienNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "he_thong_nguon_id", insertable = false, updatable = false)
    private HeThongNgoai heThongNguon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hoc_ky_id", insertable = false, updatable = false)
    private HocKy hocKy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "can_bo_id", insertable = false, updatable = false)
    private CanBo canBo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hoc_phan_id", insertable = false, updatable = false)
    private HocPhan hocPhan;

    public LopHocPhan() {}

    public Long getId() { return id; }
    public Long getHeThongNguonId() { return heThongNguonId; }
    public void setHeThongNguonId(Long value) { this.heThongNguonId = value; }
    public String getMaDinhDanhBenNgoai() { return maDinhDanhBenNgoai; }
    public void setMaDinhDanhBenNgoai(String value) { this.maDinhDanhBenNgoai = value; }
    public String getMaLopHocPhan() { return maLopHocPhan; }
    public void setMaLopHocPhan(String value) { this.maLopHocPhan = value; }
    public String getTenLopHocPhan() { return tenLopHocPhan; }
    public void setTenLopHocPhan(String value) { this.tenLopHocPhan = value; }
    public Long getHocKyId() { return hocKyId; }
    public void setHocKyId(Long value) { this.hocKyId = value; }
    public String getHocKyIdGocNguon() { return hocKyIdGocNguon; }
    public void setHocKyIdGocNguon(String value) { this.hocKyIdGocNguon = value; }
    public Long getCanBoId() { return canBoId; }
    public void setCanBoId(Long value) { this.canBoId = value; }
    public String getCanBoIdGocNguon() { return canBoIdGocNguon; }
    public void setCanBoIdGocNguon(String value) { this.canBoIdGocNguon = value; }
    public Long getHocPhanId() { return hocPhanId; }
    public void setHocPhanId(Long value) { this.hocPhanId = value; }
    public String getHocPhanIdGocNguon() { return hocPhanIdGocNguon; }
    public void setHocPhanIdGocNguon(String value) { this.hocPhanIdGocNguon = value; }
    public OffsetDateTime getNgayCapNhatNguon() { return ngayCapNhatNguon; }
    public void setNgayCapNhatNguon(OffsetDateTime value) { this.ngayCapNhatNguon = value; }
    public OffsetDateTime getThoiDiemCapNhatNguon() { return thoiDiemCapNhatNguon; }
    public void setThoiDiemCapNhatNguon(OffsetDateTime value) { this.thoiDiemCapNhatNguon = value; }
    public OffsetDateTime getThoiDiemDongBo() { return thoiDiemDongBo; }
    public void setThoiDiemDongBo(OffsetDateTime value) { this.thoiDiemDongBo = value; }
    public OffsetDateTime getThoiDiemTao() { return thoiDiemTao; }
    public void setThoiDiemTao(OffsetDateTime value) { this.thoiDiemTao = value; }
    public OffsetDateTime getThoiDiemCapNhat() { return thoiDiemCapNhat; }
    public void setThoiDiemCapNhat(OffsetDateTime value) { this.thoiDiemCapNhat = value; }
    public String getSha256BanGhiNguon() { return sha256BanGhiNguon; }
    public void setSha256BanGhiNguon(String value) { this.sha256BanGhiNguon = value; }
    public String getPhienBanAnhXa() { return phienBanAnhXa; }
    public void setPhienBanAnhXa(String value) { this.phienBanAnhXa = value; }
    public String getTrangThaiChuanHoa() { return trangThaiChuanHoa; }
    public void setTrangThaiChuanHoa(String value) { this.trangThaiChuanHoa = value; }
    public String getLoiChuanHoa() { return loiChuanHoa; }
    public void setLoiChuanHoa(String value) { this.loiChuanHoa = value; }
    public Boolean getDangHienDienNguon() { return dangHienDienNguon; }
    public void setDangHienDienNguon(Boolean value) { this.dangHienDienNguon = value; }
    public HeThongNgoai getHeThongNguon() { return heThongNguon; }
    public HocKy getHocKy() { return hocKy; }
    public CanBo getCanBo() { return canBo; }
    public HocPhan getHocPhan() { return hocPhan; }
}
