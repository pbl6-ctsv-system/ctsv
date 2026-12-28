package pbl6.ctsv.shcn.lichhop.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DoiTuongApDung;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.phancongkhoa.entity.PhanCongGvcnKhoa;

/** One participating class per round; external class, teacher and room codes remain scalar. */
@Entity
@Table(name = "shcn_lich_hop_lop", schema = "shcn")
@DynamicUpdate
public class LichHopLop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "ma_phan_cong_khoa", nullable = false)
    private Long maPhanCongKhoa;
    @Column(name = "ma_doi_tuong_ap_dung", nullable = false)
    private Long maDoiTuongApDung;
    @Column(name = "ma_lop", nullable = false, length = 32)
    private String maLop;
    @Column(name = "ma_giao_vien", nullable = false, length = 32)
    private String maGiaoVien;
    @Column(name = "ma_khoa", nullable = false, length = 32)
    private String maKhoa;
    @Column(name = "hinh_thuc", nullable = false, length = 16)
    private String hinhThuc;
    @Column(name = "ngay_hop")
    private LocalDate ngayHop;
    @Column(name = "tiet_dau")
    private Short tietDau;
    @Column(name = "tiet_cuoi")
    private Short tietCuoi;
    @Column(name = "ma_phong", length = 32)
    private String maPhong;
    @Column(name = "trang_thai_xep_lich", nullable = false, length = 40)
    private String trangThaiXepLich;
    @Column(name = "ma_yeu_cau_xep_lich", length = 128)
    private String maYeuCauXepLich;
    @Column(name = "ma_dat_phong", length = 128)
    private String maDatPhong;
    @Nationalized
    @Column(name = "loi_xep_lich", columnDefinition = "nvarchar(max)")
    private String loiXepLich;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ghi", nullable = false, insertable = false, updatable = false, columnDefinition = "rowversion")
    private byte[] phienBanGhi;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ma_dot", nullable = false, insertable = false, updatable = false)
    private DotSinhHoat dot;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ma_phan_cong_khoa", nullable = false, insertable = false, updatable = false)
    private PhanCongGvcnKhoa phanCongKhoa;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ma_doi_tuong_ap_dung", nullable = false, insertable = false, updatable = false)
    private DoiTuongApDung doiTuongApDung;

    protected LichHopLop() {
    }

    public LichHopLop(long maDot, long maPhanCongKhoa, long maDoiTuongApDung, String maLop, String maGiaoVien,
            String maKhoa, String hinhThuc, OffsetDateTime now) {
        this.maDot = maDot;
        this.maPhanCongKhoa = maPhanCongKhoa;
        this.maDoiTuongApDung = maDoiTuongApDung;
        this.maLop = maLop;
        this.maGiaoVien = maGiaoVien;
        this.maKhoa = maKhoa;
        this.hinhThuc = hinhThuc;
        this.trangThaiXepLich = "CHUA_XEP_LICH";
        this.ngayTao = now;
        this.ngayCapNhat = now;
    }

    public Long getId() {
        return id;
    }

    /** CV-03 preserves valid bookings and releases only classes whose mode/date became invalid. */
    public void reconcile(long audience, String mode, LocalDate from, LocalDate until, OffsetDateTime now) {
        boolean reset = !mode.equals(hinhThuc)
                || ngayHop != null && (ngayHop.isBefore(from) || ngayHop.isAfter(until));
        boolean changed = reset || !java.util.Objects.equals(maDoiTuongApDung, audience);
        maDoiTuongApDung = audience;
        hinhThuc = mode;
        if (reset) {
            ngayHop = null;
            tietDau = null;
            tietCuoi = null;
            maPhong = null;
            maDatPhong = null;
            loiXepLich = null;
            maYeuCauXepLich = null;
            trangThaiXepLich = "CHUA_XEP_LICH";
        }
        if (changed)
            ngayCapNhat = now;
    }

    public Long getMaDot() {
        return maDot;
    }

    public Long getMaPhanCongKhoa() {
        return maPhanCongKhoa;
    }

    public Long getMaDoiTuongApDung() {
        return maDoiTuongApDung;
    }

    public String getMaLop() {
        return maLop;
    }

    public String getMaGiaoVien() {
        return maGiaoVien;
    }

    public String getMaKhoa() {
        return maKhoa;
    }

    public String getHinhThuc() {
        return hinhThuc;
    }

    public LocalDate getNgayHop() {
        return ngayHop;
    }

    public Short getTietDau() {
        return tietDau;
    }

    public Short getTietCuoi() {
        return tietCuoi;
    }

    public String getMaPhong() {
        return maPhong;
    }

    public String getTrangThaiXepLich() {
        return trangThaiXepLich;
    }

    public String getMaYeuCauXepLich() {
        return maYeuCauXepLich;
    }

    public String getMaDatPhong() {
        return maDatPhong;
    }

    public String getLoiXepLich() {
        return loiXepLich;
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

    public PhanCongGvcnKhoa getPhanCongKhoa() {
        return phanCongKhoa;
    }

    public DoiTuongApDung getDoiTuongApDung() {
        return doiTuongApDung;
    }
}
