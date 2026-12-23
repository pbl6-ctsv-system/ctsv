package pbl6.ctsv.mghp.entity.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P08Benefit")
@Table(name = "mghp_quyen_huong", schema = "dbo")
public class EligibilityBenefit extends MghpRow {

    @Column(name = "ma_quyen_huong", nullable = false, columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "sinh_vien_id", nullable = false)
    public Long studentId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "chuong_trinh_dao_tao_id")
    public Long programId;

    @Column(name = "chinh_sach_id", nullable = false)
    public Long policyId;

    @Column(name = "phien_ban_ho_so_nguon_id")
    public Long submissionId;

    @Column(name = "phien_ban_chinh_sach_id")
    public Long policyVersionId;

    @Column(name = "dong_qd_cong_nhan_id")
    public Long decisionLineId;

    @Column(name = "hoc_ky_bat_dau_huong_id")
    public Long startSemesterId;

    @Column(name = "hoc_ky_ket_thuc_huong_id")
    public Long endSemesterId;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "ma_pham_vi", nullable = false, columnDefinition = "nvarchar(128)")
    public String scopeCode;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "ty_le_giam", precision = 12, scale = 9)
    public BigDecimal rate;

    @Column(name = "ngay_cong_nhan_tu")
    public LocalDate from;

    @Column(name = "ngay_cong_nhan_den")
    public LocalDate to;

    @Column(name = "ngay_hieu_luc_thu_hoi")
    public LocalDate revokedOn;

    @Column(name = "thoi_diem_ra_soat_tiep")
    public LocalDate nextReviewOn;

    @Column(name = "ly_do_can_ra_soat", columnDefinition = "nvarchar(max)")
    public String reviewReason;

    @Column(name = "che_do_cap_nhat_minh_chung", columnDefinition = "nvarchar(128)")
    public String updateMode;

    @Column(name = "nhom_don_vi_cong_tac", columnDefinition = "nvarchar(128)")
    public String employmentUnitGroup;

    @Column(name = "tinh_trang_xac_nhan_chu_ky", columnDefinition = "nvarchar(128)")
    public String cycleStatus;

    @Column(name = "thoi_diem_cap_nhat")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime updatedAt;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
