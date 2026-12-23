package pbl6.ctsv.mghp.entity.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicUpdate;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P10Candidate")
@Table(name = "mghp_ung_vien_phien_ban_qd", schema = "dbo")
@DynamicUpdate
public class DecisionCandidate extends MghpRow {

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "phien_ban_qd_id")
    public Long versionId;

    @Column(name = "danh_gia_dieu_kien_id")
    public Long evaluationId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "hoc_ky_id")
    public Long semesterId;

    @Column(name = "ma_pham_vi", columnDefinition = "nvarchar(128)")
    public String scope;

    @Column(name = "ty_le_giam_luc_chot", precision = 12, scale = 9)
    public BigDecimal rate;

    @Column(name = "ngay_du_dieu_kien_tu")
    public LocalDate from;

    @Column(name = "ngay_du_dieu_kien_den")
    public LocalDate to;

    @Column(name = "trang_thai_lua_chon", columnDefinition = "nvarchar(128)")
    public String selection;

    @Column(name = "ma_ly_do", columnDefinition = "nvarchar(2000)")
    public String reasonCode;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "khoang_du_dieu_kien_id")
    public Long periodId;

}
