package pbl6.ctsv.shcn.kiennghi.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;

@Entity
@Table(name = "shcn_kien_nghi", schema = "shcn")
public class KienNghi {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "loai_ban_ghi", nullable = false, length = 40)
    private String loaiBanGhi;
    @Column(name = "ma_bien_ban")
    private Long maBienBan;
    @Column(name = "ma_khoa", length = 32)
    private String maKhoa;
    @Nationalized
    @Column(name = "noi_dung", nullable = false, columnDefinition = "nvarchar(max)")
    private String noiDung;
    @Column(name = "loai_nguoi_de_xuat", length = 16)
    private String loaiNguoiDeXuat;
    @Column(name = "duoc_chon_gui_ctsv")
    private Boolean duocChonGuiCtsv;
    @Column(name = "ma_kien_nghi_tong_hop")
    private Long maKienNghiTongHop;
    @Nationalized
    @Column(name = "ds_ma_don_vi_lien_quan", length = 300, columnDefinition = "nvarchar(300)")
    private String dsMaDonViLienQuan;
    @Column(name = "trang_thai_phan_loai", nullable = false, length = 40)
    private String trangThaiPhanLoai;
    @Column(name = "ma_nguoi_cap_nhat", nullable = false, length = 128)
    private String maNguoiCapNhat;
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
    @JoinColumn(name = "ma_bien_ban", insertable = false, updatable = false)
    private BienBanLop bienBan;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_kien_nghi_tong_hop", insertable = false, updatable = false)
    private KienNghi kienNghiTongHop;

    protected KienNghi() {
    }

    public static KienNghi original(long dot, long minutes, String faculty, String proposer, String content,
            String actor, OffsetDateTime now) {
        var row = new KienNghi();
        row.maDot = dot;
        row.maBienBan = minutes;
        row.maKhoa = faculty;
        row.loaiBanGhi = "GOC";
        row.loaiNguoiDeXuat = proposer;
        row.noiDung = content;
        row.duocChonGuiCtsv = false;
        row.trangThaiPhanLoai = "CHUA_PHAN_LOAI";
        row.maNguoiCapNhat = actor;
        row.ngayTao = now;
        row.ngayCapNhat = now;
        return row;
    }

    public void reviseDraft(String content, String actor, OffsetDateTime now) {
        noiDung = content;
        maNguoiCapNhat = actor;
        ngayCapNhat = now;
    }

    public static KienNghi summary(long dot, String content, String units, String actor, OffsetDateTime now) {
        var row = new KienNghi();
        row.maDot = dot;
        row.loaiBanGhi = "TONG_HOP";
        row.noiDung = content;
        row.dsMaDonViLienQuan = units;
        row.trangThaiPhanLoai = units == null ? "CHUA_PHAN_LOAI" : "DA_GAN_DON_VI";
        row.maNguoiCapNhat = actor;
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

    public String getLoaiBanGhi() {
        return loaiBanGhi;
    }

    public Long getMaBienBan() {
        return maBienBan;
    }

    public String getMaKhoa() {
        return maKhoa;
    }

    public String getNoiDung() {
        return noiDung;
    }

    public String getLoaiNguoiDeXuat() {
        return loaiNguoiDeXuat;
    }

    public Boolean getDuocChonGuiCtsv() {
        return duocChonGuiCtsv;
    }

    public Long getMaKienNghiTongHop() {
        return maKienNghiTongHop;
    }

    public String getDsMaDonViLienQuan() {
        return dsMaDonViLienQuan;
    }

    public String getTrangThaiPhanLoai() {
        return trangThaiPhanLoai;
    }

    public String getMaNguoiCapNhat() {
        return maNguoiCapNhat;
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

    public BienBanLop getBienBan() {
        return bienBan;
    }

    public KienNghi getKienNghiTongHop() {
        return kienNghiTongHop;
    }
}
