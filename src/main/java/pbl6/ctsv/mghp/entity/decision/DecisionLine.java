package pbl6.ctsv.mghp.entity.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicUpdate;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P10Line")
@Table(name = "mghp_dong_qd", schema = "dbo")
@DynamicUpdate
public class DecisionLine extends MghpRow {

    @Column(name = "phien_ban_qd_id")
    public Long versionId;

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "hoc_ky_ap_dung_id")
    public Long semesterId;

    @Column(name = "phien_ban_chinh_sach_id")
    public Long policyVersionId;

    @Column(name = "quyen_huong_nguon_id")
    public Long benefitId;

    @Column(name = "danh_gia_dieu_kien_id")
    public Long evaluationId;

    @Column(name = "ma_pham_vi", columnDefinition = "nvarchar(128)")
    public String scope;

    @Column(name = "ty_le_giam", precision = 12, scale = 9)
    public BigDecimal rate;

    @Column(name = "loai_thao_tac", columnDefinition = "nvarchar(128)")
    public String operation;

    @Column(name = "sha256_dong", columnDefinition = "varchar(64)")
    public String hash;

    @Column(name = "phien_ban_ho_so_nguon_id")
    public Long submissionId;

    @Column(name = "ung_vien_id")
    public Long candidateId;

    @Column(name = "mssv_luc_chot", columnDefinition = "nvarchar(64)")
    public String studentCode;

    @Column(name = "ho_ten_luc_chot", columnDefinition = "nvarchar(512)")
    public String fullName;

    @Column(name = "ma_lop_luc_chot", columnDefinition = "nvarchar(128)")
    public String classCode;

    @Column(name = "ten_chinh_sach_luc_chot", columnDefinition = "nvarchar(512)")
    public String policyName;

    @Column(name = "hoc_ky_bat_dau_huong_id")
    public Long startSemesterId;

    @Column(name = "hoc_ky_ket_thuc_huong_id")
    public Long endSemesterId;

    @Column(name = "ngay_huong_tu")
    public LocalDate from;

    @Column(name = "ngay_huong_den")
    public LocalDate to;

    @Column(name = "pham_vi_thoi_gian_huong", columnDefinition = "nvarchar(128)")
    public String timeScope;

}
