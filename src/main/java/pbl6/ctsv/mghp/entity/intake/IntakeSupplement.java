package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity(name = "P06Supplement")
@Table(name = "mghp_yeu_cau_bo_sung", schema = "dbo")
public class IntakeSupplement extends MghpRow {

    @Column(name = "ngu_canh_minh_chung_id")
    public Long evidenceContextId;

    @Column(name = "hoc_ky_minh_chung_id")
    public Long evidenceSemesterId;

    @Column(name = "phien_ban_noi_dung_id")
    public Long contentRevisionId;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "ma_phat_hanh", columnDefinition = "uniqueidentifier")
    public UUID dispatchId;

    @Column(name = "ket_qua_ket_thuc", columnDefinition = "nvarchar(32)")
    public String closureOutcome;

    @Column(name = "ho_so_id", nullable = false)
    public Long applicationId;

    @Column(name = "phien_ban_lam_co_so_id", nullable = false)
    public Long baseVersionId;

    @Column(name = "so_vong", nullable = false)
    public Integer number;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "han_xu_ly", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime deadline;

    @Column(name = "nguoi_yeu_cau_id")
    public Long requestedBy;

    @Column(name = "thoi_diem_yeu_cau", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime requestedAt;

    @Column(name = "thoi_diem_nhan_phan_hoi", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime respondedAt;

    @Column(name = "thoi_diem_dong", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime closedAt;

    @Column(name = "dot_tiep_nhan_id")
    public Long receivingRoundId;

    @Column(name = "quyen_huong_id")
    public Long benefitId;

    @Column(name = "loai_dot_cap_nhat", columnDefinition = "nvarchar(128)")
    public String updateType;

    @Generated(event = { EventType.INSERT, EventType.UPDATE })
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ky_thuat", nullable = false, insertable = false, updatable = false, length = 8,
            columnDefinition = "rowversion")
    public byte[] fence;

}
