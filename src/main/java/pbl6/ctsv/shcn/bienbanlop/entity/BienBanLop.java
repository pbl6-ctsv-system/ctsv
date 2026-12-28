package pbl6.ctsv.shcn.bienbanlop.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.lichhop.entity.LichHopLop;
import pbl6.ctsv.shcn.dotsinhhoat.entity.MauBienBan;

@Entity
@Table(name = "shcn_bien_ban_lop", schema = "shcn")
public class BienBanLop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "ma_khoa", nullable = false, length = 32)
    private String maKhoa;
    @Column(name = "ma_lich_hop", nullable = false)
    private Long maLichHop;
    @Column(name = "ma_mau", nullable = false)
    private Long maMau;
    @Column(name = "tong_so_sv")
    private Integer tongSoSv;
    @Column(name = "so_sv_co_mat")
    private Integer soSvCoMat;
    @Column(name = "so_sv_vang_mat")
    private Integer soSvVangMat;
    @Nationalized
    @Column(name = "noi_dung", nullable = false, columnDefinition = "nvarchar(max)")
    private String noiDung;
    @Nationalized
    @Column(name = "thong_tin_chot", nullable = false, columnDefinition = "nvarchar(max)")
    private String thongTinChot;
    @Column(name = "ma_sinh_vien_lop_truong", length = 32)
    private String maSinhVienLopTruong;
    @Column(name = "ma_giao_vien_ky", length = 32)
    private String maGiaoVienKy;
    @Column(name = "trang_thai", nullable = false, length = 40)
    private String trangThai;
    @Column(name = "ma_ho_so_tai_lieu", length = 128)
    private String maHoSoTaiLieu;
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
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_lich_hop", insertable = false, updatable = false)
    private LichHopLop lichHop;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_mau", insertable = false, updatable = false)
    private MauBienBan mau;

    protected BienBanLop() {
    }

    public static BienBanLop draft(long dot, String faculty, long schedule, long template, String president,
            Integer total, Integer present, Integer absent, String content, String snapshot,
            OffsetDateTime now) {
        var row = new BienBanLop();
        row.maDot = dot;
        row.maKhoa = faculty;
        row.maLichHop = schedule;
        row.maMau = template;
        row.maSinhVienLopTruong = president;
        row.tongSoSv = total;
        row.soSvCoMat = present;
        row.soSvVangMat = absent;
        row.noiDung = content;
        row.thongTinChot = snapshot;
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

    public Long getMaLichHop() {
        return maLichHop;
    }

    public Long getMaMau() {
        return maMau;
    }

    public Integer getTongSoSv() {
        return tongSoSv;
    }

    public Integer getSoSvCoMat() {
        return soSvCoMat;
    }

    public Integer getSoSvVangMat() {
        return soSvVangMat;
    }

    public String getNoiDung() {
        return noiDung;
    }

    public String getThongTinChot() {
        return thongTinChot;
    }

    public String getMaSinhVienLopTruong() {
        return maSinhVienLopTruong;
    }

    public String getMaGiaoVienKy() {
        return maGiaoVienKy;
    }

    public String getTrangThai() {
        return trangThai;
    }

    public String getMaHoSoTaiLieu() {
        return maHoSoTaiLieu;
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

    public LichHopLop getLichHop() {
        return lichHop;
    }

    public MauBienBan getMau() {
        return mau;
    }
}
