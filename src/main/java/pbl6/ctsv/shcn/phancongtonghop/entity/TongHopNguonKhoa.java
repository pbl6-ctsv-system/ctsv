package pbl6.ctsv.shcn.phancongtonghop.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;
import pbl6.ctsv.shcn.phancongkhoa.entity.DanhSachPhanCongKhoa;

@Entity
@Table(name = "shcn_tong_hop_nguon_khoa", schema = "shcn")
@DynamicUpdate
public class TongHopNguonKhoa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false) private Long id;
    @Column(name = "ma_danh_sach_tong_hop", nullable = false) private Long maDanhSachTongHop;
    @Column(name = "ma_danh_sach_khoa", nullable = false) private Long maDanhSachKhoa;
    @Column(name = "ma_khoa", nullable = false, length = 32) private String maKhoa;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ma_danh_sach_tong_hop", nullable = false, insertable = false, updatable = false)
    private DanhSachPhanCongTongHop danhSachTongHop;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ma_danh_sach_khoa", nullable = false, insertable = false, updatable = false)
    private DanhSachPhanCongKhoa danhSachKhoa;

    protected TongHopNguonKhoa() {}

    public TongHopNguonKhoa(long maDanhSachTongHop, long maDanhSachKhoa, String maKhoa) {
        this.maDanhSachTongHop = maDanhSachTongHop;
        this.maDanhSachKhoa = maDanhSachKhoa;
        this.maKhoa = maKhoa;
    }

    public Long getId() { return id; }
    public Long getMaDanhSachTongHop() { return maDanhSachTongHop; }
    public Long getMaDanhSachKhoa() { return maDanhSachKhoa; }
    public String getMaKhoa() { return maKhoa; }
    public DanhSachPhanCongTongHop getDanhSachTongHop() { return danhSachTongHop; }
    public DanhSachPhanCongKhoa getDanhSachKhoa() { return danhSachKhoa; }
}
