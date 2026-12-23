package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08Evidence")
@Table(name = "mghp_can_cu_danh_gia", schema = "dbo")
public class EligibilityEvidence extends MghpRow {

    @Column(name = "xac_nhan_minh_chung_id")
    public Long evidenceConfirmationId;

    @Column(name = "danh_gia_dieu_kien_id", nullable = false)
    public Long evaluationId;

    @Column(name = "giay_to_ho_so_id", nullable = false)
    public Long documentId;

    @Column(name = "ket_qua_tieu_chi_id")
    public Long criterionResultId;

    @Column(name = "ngay_ap_dung_tu")
    public LocalDate from;

    @Column(name = "ngay_ap_dung_den")
    public LocalDate to;

    @Column(name = "ket_qua_su_dung", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "nguoi_xac_nhan_id")
    public Long actor;

    @Column(name = "thoi_diem_xac_nhan")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
