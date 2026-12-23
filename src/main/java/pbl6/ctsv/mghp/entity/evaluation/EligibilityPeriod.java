package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08Period")
@Table(name = "mghp_khoang_du_dieu_kien", schema = "dbo")
public class EligibilityPeriod extends MghpRow {

    @Column(name = "danh_gia_dieu_kien_id", nullable = false)
    public Long evaluationId;

    @Column(name = "ngay_bat_dau", nullable = false)
    public LocalDate from;

    @Column(name = "ngay_ket_thuc", nullable = false)
    public LocalDate to;

    @Column(name = "can_cu_thoi_gian", columnDefinition = "nvarchar(max)")
    public String evidence;

    @Column(name = "nguoi_xac_nhan_id")
    public Long actor;

    @Column(name = "thoi_diem_xac_nhan")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
