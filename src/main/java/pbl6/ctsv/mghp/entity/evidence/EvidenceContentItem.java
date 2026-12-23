package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELContentItem")
@Table(name = "mghp_muc_phien_ban_bo_sung", schema = "dbo")
public class EvidenceContentItem extends MghpRow {

    @Column(name = "phien_ban_id", nullable = false)
    public Long revisionId;

    @Column(name = "nghia_vu_id", nullable = false)
    public Long dutyId;

    @Column(name = "quy_tac_ap_dung", nullable = false, columnDefinition = "nvarchar(max)")
    public String rules;

    @Column(name = "ly_do", nullable = false, columnDefinition = "nvarchar(4000)")
    public String reason;

}
