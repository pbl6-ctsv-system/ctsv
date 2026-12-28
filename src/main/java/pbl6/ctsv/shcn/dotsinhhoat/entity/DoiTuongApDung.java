package pbl6.ctsv.shcn.dotsinhhoat.entity;

import jakarta.persistence.*;
import java.time.*;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.DoiTuong;

@Entity
@Table(name = "shcn_doi_tuong_ap_dung", schema = "shcn")
public class DoiTuongApDung {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "ma_dot", nullable = false)
    private Long maDot;
    @Column(name = "loai_doi_tuong", nullable = false, length = 40)
    private String loaiDoiTuong;
    @Column(name = "ma_doi_tuong", nullable = false, length = 32)
    private String maDoiTuong;
    @Column(name = "hinh_thuc", nullable = false, length = 16)
    private String hinhThuc;
    @Column(name = "tu_ngay", nullable = false)
    private LocalDate tuNgay;
    @Column(name = "den_ngay", nullable = false)
    private LocalDate denNgay;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayTao;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ma_dot", insertable = false, updatable = false)
    private DotSinhHoat dot;

    protected DoiTuongApDung() {
    }

    public static DoiTuongApDung create(long root, DoiTuong d, OffsetDateTime now) {
        var row = new DoiTuongApDung();
        row.maDot = root;
        row.ngayTao = now;
        row.configure(d, now);
        return row;
    }

    public void configure(DoiTuong d, OffsetDateTime now) {
        loaiDoiTuong = d.loaiDoiTuong();
        maDoiTuong = d.maDoiTuong();
        hinhThuc = d.hinhThuc();
        tuNgay = d.tuNgay();
        denNgay = d.denNgay();
        ngayCapNhat = now;
    }

    public Long id() {
        return id;
    }

    public DoiTuong dto() {
        return new DoiTuong(loaiDoiTuong, maDoiTuong, hinhThuc, tuNgay, denNgay);
    }
}
