package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity(name = "P06Application")
@Table(name = "mghp_ho_so", schema = "dbo")
public class IntakeApplication extends MghpRow {

    @Column(name = "ma_ho_so", nullable = false, columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "dot_xet_id", nullable = false)
    public Long roundId;

    @Column(name = "sinh_vien_id", nullable = false)
    public Long studentId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "chuong_trinh_dao_tao_id")
    public Long programId;

    @Column(name = "che_do_nguon", columnDefinition = "nvarchar(16)")
    public String sourceMode;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "nguon", columnDefinition = "nvarchar(128)")
    public String source;

    @Column(name = "phien_ban_dong")
    public Integer closedRevision;

    @Column(name = "ly_do_rut_ho_so", columnDefinition = "nvarchar(max)")
    public String withdrawReason;

    @Column(name = "thoi_diem_nop", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime submittedAt;

    @Column(name = "nguoi_tao_id")
    public Long createdBy;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

    @Column(name = "thoi_diem_cap_nhat", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime updatedAt;

    @Column(name = "chinh_sach_id", nullable = false)
    public Long policyId;

    @Column(name = "phien_ban_chinh_sach_id", nullable = false)
    public Long policyVersionId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ky_thuat", nullable = false, insertable = false, updatable = false, length = 8,
            columnDefinition = "rowversion")
    public byte[] fence;

}
