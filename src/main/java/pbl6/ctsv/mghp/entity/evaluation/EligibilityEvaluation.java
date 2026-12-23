package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08Evaluation")
@Table(name = "mghp_danh_gia_dieu_kien", schema = "dbo")
public class EligibilityEvaluation extends MghpRow {

    @jakarta.persistence.Transient
    public boolean sisSourceRequested;

    @Column(name = "ngu_canh_minh_chung_id")
    public Long evidenceContextId;

    @Column(name = "sinh_vien_id", nullable = false)
    public Long studentId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "chuong_trinh_dao_tao_id")
    public Long programId;

    @Column(name = "du_lieu_dao_tao_nguon", columnDefinition = "nvarchar(max)")
    public String trainingSourceJson;

    @Column(name = "xac_minh_du_lieu_dao_tao", columnDefinition = "nvarchar(max)")
    public String trainingResolutionJson;

    @Column(name = "hoc_ky_ap_dung_id", nullable = false)
    public Long semesterId;

    @Column(name = "phien_ban_chinh_sach_id", nullable = false)
    public Long policyVersionId;

    @Column(name = "ho_so_nguon_id")
    public Long applicationId;

    @Column(name = "phien_ban_ho_so_nguon_id")
    public Long submissionId;

    @Column(name = "quyen_huong_nguon_id")
    public Long benefitId;

    @Column(name = "phien_ban_cap_nhat_minh_chung_id")
    public Long updateSubmissionId;

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "checklist_online_id")
    public Long onlineChecklistId;

    @Column(name = "ma_pham_vi", nullable = false, columnDefinition = "nvarchar(128)")
    public String scopeCode;

    @Column(name = "trang_thai_xu_ly", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "ket_qua", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "ly_do_ket_luan", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "can_cu_xet_thoi_gian", columnDefinition = "nvarchar(max)")
    public String timeEvidence;

    @Column(name = "so_phien_ban_danh_gia", nullable = false)
    public Integer revision;

    @Column(name = "la_ban_hien_hanh")
    public Boolean current;

    @Column(name = "danh_gia_truoc_id")
    public Long previousId;

    @Column(name = "ly_do_danh_gia_lai", columnDefinition = "nvarchar(max)")
    public String revisionReason;

    @Column(name = "ngay_tinh_tuoi")
    public LocalDate ageReferenceDate;

    @Column(name = "ngay_sinh_dung_de_xet")
    public LocalDate birthDateUsed;

    @Column(name = "lich_su_trang_thai_sv_id")
    public Long statusHistoryId;

    @Column(name = "nguoi_danh_gia_id")
    public Long assessedBy;

    @Column(name = "thoi_diem_danh_gia")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime assessedAt;

    @Column(name = "du_lieu_nguon_tinh_den")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime observedAt;

    @Column(name = "phien_ban_quy_tac", columnDefinition = "nvarchar(128)")
    public String ruleVersion;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
