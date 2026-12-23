package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08Criterion")
@Table(name = "mghp_ket_qua_tieu_chi", schema = "dbo")
public class EligibilityCriterion extends MghpRow {

    @Column(name = "danh_gia_dieu_kien_id", nullable = false)
    public Long evaluationId;

    @Column(name = "tieu_chi_chinh_sach_id", nullable = false)
    public Long criterionId;

    @Column(name = "ket_qua", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "ma_ly_do", columnDefinition = "nvarchar(2000)")
    public String reasonCode;

    @Column(name = "nhan_xet", columnDefinition = "nvarchar(max)")
    public String note;

    @Column(name = "nguoi_danh_gia_id")
    public Long actor;

    @Column(name = "thoi_diem_danh_gia")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
