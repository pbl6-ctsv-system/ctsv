package pbl6.ctsv.shcn.thongbaodot.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;

@Entity
@Table(name = "shcn_thong_bao_dot", schema = "shcn")
public class ThongBaoDot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "phien_ban", nullable = false)
    private Integer phienBan;
    @Column(name = "trang_thai", nullable = false, length = 40)
    private String trangThai;
    @Column(name = "ma_ho_so_tai_lieu", length = 128)
    private String maHoSoTaiLieu;
    @Column(name = "ma_nguoi_tao", nullable = false, length = 128)
    private String maNguoiTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_trinh_ky", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTrinhKy;
    @Column(name = "ma_nguoi_duyet_ky", length = 128)
    private String maNguoiDuyetKy;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_duyet_ky", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayDuyetKy;
    @Nationalized
    @Column(name = "ly_do_tra_lai", columnDefinition = "nvarchar(max)")
    private String lyDoTraLai;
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

    protected ThongBaoDot() {
    }

    public static ThongBaoDot draft(long dot, int version, String document, String account,
            OffsetDateTime now) {
        var row = new ThongBaoDot();
        row.maDot = dot;
        row.phienBan = version;
        row.trangThai = "NHAP";
        row.maHoSoTaiLieu = document;
        row.maNguoiTao = account;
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

    public Integer getPhienBan() {
        return phienBan;
    }

    public String getTrangThai() {
        return trangThai;
    }

    public String getMaHoSoTaiLieu() {
        return maHoSoTaiLieu;
    }

    public String getMaNguoiTao() {
        return maNguoiTao;
    }

    public OffsetDateTime getNgayTrinhKy() {
        return ngayTrinhKy;
    }

    public String getMaNguoiDuyetKy() {
        return maNguoiDuyetKy;
    }

    public OffsetDateTime getNgayDuyetKy() {
        return ngayDuyetKy;
    }

    public String getLyDoTraLai() {
        return lyDoTraLai;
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
