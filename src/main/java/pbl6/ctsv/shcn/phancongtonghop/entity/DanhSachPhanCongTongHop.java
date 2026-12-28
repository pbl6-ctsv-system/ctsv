package pbl6.ctsv.shcn.phancongtonghop.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** SHCN-owned aggregate. Foundation, IAM and document references remain scalar. */
@Entity
@Table(name = "shcn_danh_sach_phan_cong_tong_hop", schema = "shcn")
@DynamicUpdate
public class DanhSachPhanCongTongHop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Nationalized
    @Column(name = "nam_hoc", nullable = false, length = 20)
    private String namHoc;
    @Column(name = "ma_hoc_ky", length = 32)
    private String maHocKy;
    @Column(name = "phien_ban", nullable = false)
    private Integer phienBan;
    @Column(name = "ma_danh_sach_truoc")
    private Long maDanhSachTruoc;
    @Column(name = "trang_thai", nullable = false, length = 40)
    private String trangThai;
    @Column(name = "ma_nguoi_tong_hop", nullable = false, length = 128)
    private String maNguoiTongHop;
    @Column(name = "ma_nguoi_xac_nhan", length = 128)
    private String maNguoiXacNhan;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_xac_nhan", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayXacNhan;
    @Nationalized
    @Column(name = "ly_do_tra_lai", columnDefinition = "nvarchar(max)")
    private String lyDoTraLai;
    @Column(name = "ma_ho_so_tai_lieu", length = 128)
    private String maHoSoTaiLieu;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_co_hieu_luc", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCoHieuLuc;
    @Nationalized
    @Column(name = "ghi_chu", columnDefinition = "nvarchar(max)")
    private String ghiChu;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ghi", nullable = false, insertable = false, updatable = false, columnDefinition = "rowversion")
    private byte[] phienBanGhi;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_danh_sach_truoc", insertable = false, updatable = false)
    private DanhSachPhanCongTongHop danhSachTruoc;

    protected DanhSachPhanCongTongHop() {
    }

    public static DanhSachPhanCongTongHop nhap(String namHoc, String maHocKy, int phienBan,
            Long maDanhSachTruoc, String maNguoiTongHop, String ghiChu, OffsetDateTime now) {
        var row = new DanhSachPhanCongTongHop();
        row.namHoc = namHoc;
        row.maHocKy = maHocKy;
        row.phienBan = phienBan;
        row.maDanhSachTruoc = maDanhSachTruoc;
        row.trangThai = "NHAP";
        row.maNguoiTongHop = maNguoiTongHop;
        row.ghiChu = ghiChu;
        row.ngayTao = now;
        row.ngayCapNhat = now;
        return row;
    }

    public Long getId() {
        return id;
    }

    public String getNamHoc() {
        return namHoc;
    }

    public String getMaHocKy() {
        return maHocKy;
    }

    public Integer getPhienBan() {
        return phienBan;
    }

    public Long getMaDanhSachTruoc() {
        return maDanhSachTruoc;
    }

    public String getTrangThai() {
        return trangThai;
    }

    public String getMaNguoiTongHop() {
        return maNguoiTongHop;
    }

    public String getMaNguoiXacNhan() {
        return maNguoiXacNhan;
    }

    public OffsetDateTime getNgayXacNhan() {
        return ngayXacNhan;
    }

    public String getLyDoTraLai() {
        return lyDoTraLai;
    }

    public String getMaHoSoTaiLieu() {
        return maHoSoTaiLieu;
    }

    public OffsetDateTime getNgayCoHieuLuc() {
        return ngayCoHieuLuc;
    }

    public String getGhiChu() {
        return ghiChu;
    }

    public OffsetDateTime getNgayTao() {
        return ngayTao;
    }

    public OffsetDateTime getNgayCapNhat() {
        return ngayCapNhat;
    }

    public byte[] getPhienBanGhi() {
        return phienBanGhi == null ? null : phienBanGhi.clone();
    }

    public DanhSachPhanCongTongHop getDanhSachTruoc() {
        return danhSachTruoc;
    }
}
