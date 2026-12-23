package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity(name = "DRContinuation")
@Table(name = "mghp_luot_xet_tiep", schema = "dbo")
public class ReviewContinuation extends MghpRow {

    @Column(name = "ho_so_id")
    public Long rootId;

    @Column(name = "ung_vien_nguon_id")
    public Long candidateId;

    @Column(name = "danh_gia_nguon_id")
    public Long evaluationId;

    @Column(name = "phien_ban_qd_nguon_id")
    public Long versionId;

    @Column(name = "dot_nguon_id")
    public Long sourceRoundId;

    @Column(name = "dot_dich_id")
    public Long targetRoundId;

    @Column(name = "ngu_canh_dich_id")
    public Long contextId;

    @Column(name = "ma_thao_tac", columnDefinition = "uniqueidentifier")
    public UUID operationId;

    @Column(name = "sha256_lenh", columnDefinition = "varchar(64)")
    public String commandHash;

    @Column(name = "nguoi_tiep_nhan_id")
    public Long actorId;

    @Column(name = "thoi_diem_tiep_nhan", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
