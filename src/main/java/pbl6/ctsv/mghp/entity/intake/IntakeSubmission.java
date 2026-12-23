package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity(name = "P06Submission")
@Table(name = "mghp_phien_ban_ho_so", schema = "dbo")
public class IntakeSubmission extends MghpRow {

    @Column(name = "du_lieu_dao_tao_nguon", columnDefinition = "nvarchar(max)")
    public String trainingSourceJson;

    @Column(name = "ngu_canh_minh_chung_id")
    public Long evidenceContextId;

    @Column(name = "phien_ban_noi_dung_id")
    public Long contentRevisionId;

    @Column(name = "ho_so_id", nullable = false)
    public Long applicationId;

    @Column(name = "lan_sua_doi", nullable = false)
    public Integer revision;

    @Column(name = "sha256_du_lieu_gui", length = 64)
    public String hash;

    @Column(name = "nguoi_nop_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_nop", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime submittedAt;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

    @Column(name = "loai_lan_nop", nullable = false, columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "dot_tiep_nhan_id")
    public Long roundId;

    @Column(name = "yeu_cau_bo_sung_id")
    public Long supplementId;

    @Column(name = "quyen_huong_cap_nhat_id")
    public Long benefitId;

    @Column(name = "phien_ban_chinh_sach_ke_khai_id")
    public Long policyVersionId;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "ma_thao_tac_nop", nullable = false, columnDefinition = "uniqueidentifier")
    public UUID operationId;

    @Column(name = "ho_ten_khai_bao", nullable = false, columnDefinition = "nvarchar(512)")
    public String fullName;

    @Column(name = "so_cccd_khai_bao", nullable = false, columnDefinition = "nvarchar(64)")
    public String citizenId;

    @Column(name = "ngay_sinh_khai_bao", nullable = false)
    public LocalDate birthDate;

    @Column(name = "noi_sinh_khai_bao", nullable = false, columnDefinition = "nvarchar(512)")
    public String birthPlace;

    @Column(name = "gioi_tinh_khai_bao", nullable = false, columnDefinition = "nvarchar(128)")
    public String gender;

    @Column(name = "dan_toc_khai_bao_id", nullable = false)
    public Long ethnicityId;

    @Column(name = "ten_dan_toc_luc_nop", columnDefinition = "nvarchar(512)")
    public String ethnicityName;

    @Column(name = "lop_khai_bao_id", nullable = false)
    public Long classId;

    @Column(name = "ma_lop_luc_nop", columnDefinition = "nvarchar(128)")
    public String classCode;

    @Column(name = "mssv_khai_bao", nullable = false, columnDefinition = "nvarchar(64)")
    public String studentCode;

    @Column(name = "khoa_hoc_khai_bao_id", nullable = false)
    public Long cohortId;

    @Column(name = "ma_khoa_hoc_luc_nop", columnDefinition = "nvarchar(128)")
    public String cohortCode;

    @Column(name = "khoa_quan_ly_khai_bao_id", nullable = false)
    public Long managementUnitId;

    @Column(name = "ten_khoa_luc_nop", columnDefinition = "nvarchar(512)")
    public String managementUnitName;

    @Column(name = "dia_chi_thuong_tru_khai_bao", nullable = false, columnDefinition = "nvarchar(max)")
    public String permanentAddress;

    @Column(name = "so_dien_thoai_khai_bao", nullable = false, columnDefinition = "nvarchar(64)")
    public String phoneNumber;

    @Column(name = "ket_qua_doi_chieu_thong_tin", columnDefinition = "nvarchar(128)")
    public String comparisonStatus;

    @Column(name = "thoi_diem_lay_du_lieu_sis", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime sourceAt;

    @Column(name = "la_van_bang_thu_nhat")
    public Boolean firstDegree;

    @Column(name = "da_huong_mghp_cung_trinh_do")
    public Boolean alreadyBenefitedAtSameLevel;

    @Column(name = "dang_huong_luong_khi_di_hoc")
    public Boolean salariedWhileStudying;

    @Column(name = "cam_ket_khai_dung")
    public Boolean declarationConfirmed;

}
