package pbl6.ctsv.shcn.dotsinhhoat.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.CauHinh;

@Entity
@jakarta.persistence.Table(name = "shcn_dot_sinh_hoat", schema = "shcn")
public class DotSinhHoat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "ma_hoc_ky", nullable = false, length = 32)
    private String maHocKy;
    @Nationalized
    @Column(name = "ten_dot", nullable = false, length = 200, columnDefinition = "nvarchar(200)")
    private String tenDot;
    @Column(name = "ma_danh_sach_phan_cong_tong_hop", nullable = false)
    private Long maDanhSachPhanCongTongHop;
    @Column(name = "tiet_uu_tien_dau", nullable = false)
    private Short tietUuTienDau;
    @Column(name = "tiet_uu_tien_cuoi", nullable = false)
    private Short tietUuTienCuoi;
    @Column(name = "trang_thai", nullable = false, length = 40)
    private String trangThai;
    @Column(name = "ma_nguoi_tao", nullable = false, length = 128)
    private String maNguoiTao;
    @Column(name = "ma_thong_bao_phat_hanh")
    private Long maThongBaoPhatHanh;
    @Column(name = "ma_nguoi_phat_hanh", length = 128)
    private String maNguoiPhatHanh;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_phat_hanh", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayPhatHanh;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ghi", nullable = false, columnDefinition = "rowversion", insertable = false, updatable = false)
    private byte[] phienBanGhi;

    protected DotSinhHoat() {
    }

    public static DotSinhHoat nhap(CauHinh input, long assignment, String actor, OffsetDateTime now) {
        var d = new DotSinhHoat();
        d.maHocKy = input.maHocKy();
        d.tenDot = input.tenDot();
        d.maDanhSachPhanCongTongHop = assignment;
        d.tietUuTienDau = input.tietUuTienDau().shortValue();
        d.tietUuTienCuoi = input.tietUuTienCuoi().shortValue();
        d.trangThai = "NHAP";
        d.maNguoiTao = actor;
        d.ngayTao = now;
        d.ngayCapNhat = now;
        return d;
    }

    public Long getId() {
        return id;
    }

    public String getMaHocKy() {
        return maHocKy;
    }

    public String getTenDot() {
        return tenDot;
    }

    public Long getMaDanhSachPhanCongTongHop() {
        return maDanhSachPhanCongTongHop;
    }

    public Short getTietUuTienDau() {
        return tietUuTienDau;
    }

    public Short getTietUuTienCuoi() {
        return tietUuTienCuoi;
    }

    public String getTrangThai() {
        return trangThai;
    }

    public String getMaNguoiTao() {
        return maNguoiTao;
    }

    public Long getMaThongBaoPhatHanh() {
        return maThongBaoPhatHanh;
    }

    public String getMaNguoiPhatHanh() {
        return maNguoiPhatHanh;
    }

    public OffsetDateTime getNgayPhatHanh() {
        return ngayPhatHanh;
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
}
