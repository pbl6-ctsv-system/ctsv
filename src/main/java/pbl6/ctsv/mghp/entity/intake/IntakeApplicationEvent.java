package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity(name = "P06ApplicationEvent")
@Table(name = "mghp_nhat_ky_ho_so", schema = "dbo")
public class IntakeApplicationEvent extends MghpRow {

    @Column(name = "ngu_canh_minh_chung_id")
    public Long evidenceContextId;

    @Column(name = "nghia_vu_minh_chung_id")
    public Long evidenceDutyId;

    @Column(name = "phien_ban_noi_dung_id")
    public Long contentRevisionId;

    @Column(name = "ho_so_id", nullable = false)
    public Long applicationId;

    @Column(name = "phien_ban_ho_so_id")
    public Long versionId;

    @Column(name = "nguoi_thao_tac_id")
    public Long actorId;

    @Column(name = "loai_chu_the_thao_tac", columnDefinition = "nvarchar(128)")
    public String actorType;

    @Column(name = "hanh_dong", columnDefinition = "nvarchar(128)")
    public String action;

    @Column(name = "trang_thai_cu", columnDefinition = "nvarchar(128)")
    public String previous;

    @Column(name = "trang_thai_moi", columnDefinition = "nvarchar(128)")
    public String current;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "ma_lien_ket_yeu_cau", columnDefinition = "uniqueidentifier")
    public UUID requestId;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

    @Column(name = "yeu_cau_bo_sung_id")
    public Long supplementId;

    @Column(name = "han_cu", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime oldDeadline;

    @Column(name = "han_moi", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime newDeadline;

}
