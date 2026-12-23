package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELContentRevision")
@Table(name = "mghp_phien_ban_noi_dung_bo_sung", schema = "dbo")
public class EvidenceContentRevision extends MghpRow {

    @Column(name = "yeu_cau_id", nullable = false)
    public Long requestId;

    @Column(name = "so_phien_ban", nullable = false)
    public Integer number;

    @Column(name = "ly_do", nullable = false, columnDefinition = "nvarchar(4000)")
    public String reason;

    @Column(name = "han_nop", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime deadline;

    @Column(name = "dot_xet_luc_gui_id")
    public Long roundId;

    @Column(name = "nguoi_gui_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_gui", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
