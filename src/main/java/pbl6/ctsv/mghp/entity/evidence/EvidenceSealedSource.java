package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELSealedSource")
@Table(name = "mghp_nguon_chot_dot", schema = "dbo")
public class EvidenceSealedSource extends MghpRow {

    @Column(name = "dot_xet_id", nullable = false)
    public Long roundId;

    @Column(name = "qua_trinh_hoc_id")
    public Long processId;

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "hoc_ky_id", nullable = false)
    public Long semesterId;

    @Column(name = "ma_pham_vi", nullable = false, columnDefinition = "nvarchar(128)")
    public String scope;

    @Column(name = "phien_ban_giao_thuc", nullable = false)
    public Integer protocol;

    @Column(name = "du_lieu_nguon", nullable = false, columnDefinition = "nvarchar(max)")
    public String payload;

    @Column(name = "sha256", nullable = false, columnDefinition = "char(64)")
    public String hash;

    @Column(name = "nguoi_chot_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_chot", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
