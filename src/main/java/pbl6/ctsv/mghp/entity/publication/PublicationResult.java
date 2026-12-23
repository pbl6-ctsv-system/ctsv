package pbl6.ctsv.mghp.entity.publication;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P12Result")
@Table(name = "mghp_ket_qua_hoc_ky", schema = "dbo")
public class PublicationResult extends MghpRow {

    @Column(name = "ma_ket_qua_huong", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "lan_sua_doi")
    public Integer revision;

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "chuong_trinh_dao_tao_id")
    public Long programId;

    @Column(name = "hoc_ky_id")
    public Long semesterId;

    @Column(name = "ma_pham_vi", columnDefinition = "nvarchar(128)")
    public String scope;

    @Column(name = "phien_ban_chinh_sach_id")
    public Long policyVersionId;

    @Column(name = "dong_qd_id")
    public Long lineId;

    @Column(name = "quyen_huong_id")
    public Long benefitId;

    @Column(name = "danh_gia_dieu_kien_id")
    public Long evaluationId;

    @Column(name = "loai_huong", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "loai_thao_tac", columnDefinition = "nvarchar(128)")
    public String operation;

    @Column(name = "ty_le_giam", precision = 12, scale = 9)
    public BigDecimal rate;

    @Column(name = "la_ban_hien_hanh")
    public Boolean current;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String state;

    @Column(name = "ngay_hieu_luc")
    public LocalDate effectiveOn;

    @Column(name = "trang_thai_ke_toan", columnDefinition = "nvarchar(128)")
    public String accountingState;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "ngay_huong_tu")
    public LocalDate from;

    @Column(name = "ngay_huong_den")
    public LocalDate to;

    @Column(name = "pham_vi_thoi_gian_huong", columnDefinition = "nvarchar(128)")
    public String timeScope;

}
