package pbl6.ctsv.shcn.lichhop.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/** Temporary SHCN timetable reference; course, semester and teacher codes are scalar. */
@Entity
@Table(name = "shcn_lop_hoc_phan", schema = "shcn")
@DynamicUpdate
public class LopHocPhan {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;
    @Column(name = "ma_lop_hoc_phan", nullable = false, length = 128)
    private String maLopHocPhan;
    @Column(name = "ma_hoc_ky", nullable = false, length = 32)
    private String maHocKy;
    @Nationalized
    @Column(name = "ten_lop_hoc_phan", length = 300)
    private String tenLopHocPhan;
    @Column(name = "ma_giao_vien", length = 32)
    private String maGiaoVien;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "ngay_cap_nhat", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayCapNhat;

    protected LopHocPhan() {
    }

    public LopHocPhan(String maLopHocPhan, String maHocKy, String tenLopHocPhan, String maGiaoVien,
            OffsetDateTime ngayCapNhat) {
        this.maLopHocPhan = maLopHocPhan;
        this.maHocKy = maHocKy;
        this.tenLopHocPhan = tenLopHocPhan;
        this.maGiaoVien = maGiaoVien;
        this.ngayCapNhat = ngayCapNhat;
    }

    public Long getId() {
        return id;
    }

    public String getMaLopHocPhan() {
        return maLopHocPhan;
    }

    public String getMaHocKy() {
        return maHocKy;
    }

    public String getTenLopHocPhan() {
        return tenLopHocPhan;
    }

    public String getMaGiaoVien() {
        return maGiaoVien;
    }

    public OffsetDateTime getNgayCapNhat() {
        return ngayCapNhat;
    }
}
