package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08BenefitEvent")
@Table(name = "mghp_bien_dong_quyen_huong", schema = "dbo")
public class EligibilityBenefitEvent extends MghpRow {

    @Column(name = "quyen_huong_id", nullable = false)
    public Long benefitId;

    @Column(name = "loai_su_kien", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "ngay_hieu_luc")
    public LocalDate effectiveOn;

    @Column(name = "dong_qd_id")
    public Long decisionLineId;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "nguoi_ghi_nhan_id")
    public Long actor;

    @Column(name = "thoi_diem_ghi_nhan")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

    @Column(name = "so_phien_ban", nullable = false)
    public Integer revision;

    @Column(name = "bien_dong_truoc_id")
    public Long previousId;

    @Column(name = "ngay_ra_soat_tiep_sau")
    public LocalDate nextReviewOn;

    @Column(name = "che_do_cap_nhat_sau", columnDefinition = "nvarchar(128)")
    public String updateMode;

    @Column(name = "trang_thai_sau", columnDefinition = "nvarchar(128)")
    public String state;

    @Column(name = "hoc_ky_bat_dau_sau_id")
    public Long startSemesterId;

    @Column(name = "hoc_ky_ket_thuc_sau_id")
    public Long endSemesterId;

    @Column(name = "ngay_cong_nhan_tu_sau")
    public LocalDate from;

    @Column(name = "ngay_cong_nhan_den_sau")
    public LocalDate to;

    @Column(name = "ty_le_giam_sau", precision = 12, scale = 9)
    public BigDecimal rate;

}
