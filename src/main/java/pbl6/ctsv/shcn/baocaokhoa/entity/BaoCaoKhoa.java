package pbl6.ctsv.shcn.baocaokhoa.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;

@Entity
@Table(name = "shcn_bao_cao_khoa", schema = "shcn")
public class BaoCaoKhoa {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "ma_khoa", nullable = false, length = 32)
    private String maKhoa;
    @Column(name = "ma_thu_ky_khoa", nullable = false, length = 32)
    private String maThuKyKhoa;
    @Column(name = "ma_truong_khoa", length = 32)
    private String maTruongKhoa;
    @Nationalized
    @Column(name = "muc_i_tong_hop", nullable = false, columnDefinition = "nvarchar(max)")
    private String mucITongHop;
    @Nationalized
    @Column(name = "muc_ii_noi_dung", nullable = false, columnDefinition = "nvarchar(max)")
    private String mucIiNoiDung;
    @Column(name = "trang_thai", nullable = false, length = 40)
    private String trangThai;
    @Column(name = "ma_ho_so_tai_lieu", length = 128)
    private String maHoSoTaiLieu;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_gui_ctsv", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayGuiCtsv;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ghi", nullable = false, columnDefinition = "rowversion", insertable = false, updatable = false)
    private byte[] phienBanGhi;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_dot", insertable = false, updatable = false)
    private DotSinhHoat dot;

    protected BaoCaoKhoa() {
    }

    public static BaoCaoKhoa draft(long dot, String faculty, String secretary, String summary, String content,
            OffsetDateTime now) {
        var row = new BaoCaoKhoa();
        row.maDot = dot;
        row.maKhoa = faculty;
        row.maThuKyKhoa = secretary;
        row.mucITongHop = summary;
        row.mucIiNoiDung = content;
        row.trangThai = "DANG_SOAN";
        row.ngayTao = now;
        row.ngayCapNhat = now;
        return row;
    }

    public Long getId() {
        return id;
    }

    public Long getMaDot() {
        return maDot;
    }

    public String getMaKhoa() {
        return maKhoa;
    }

    public String getMaThuKyKhoa() {
        return maThuKyKhoa;
    }

    public String getMaTruongKhoa() {
        return maTruongKhoa;
    }

    public String getMucITongHop() {
        return mucITongHop;
    }

    public String getMucIiNoiDung() {
        return mucIiNoiDung;
    }

    public String getTrangThai() {
        return trangThai;
    }

    public String getMaHoSoTaiLieu() {
        return maHoSoTaiLieu;
    }

    public OffsetDateTime getNgayGuiCtsv() {
        return ngayGuiCtsv;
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

    public DotSinhHoat getDot() {
        return dot;
    }
}
