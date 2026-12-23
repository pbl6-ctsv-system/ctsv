package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELConfirmationBasis")
@Table(name = "mghp_can_cu_xac_nhan_minh_chung", schema = "dbo")
public class EvidenceConfirmationBasis extends MghpRow {

    @Column(name = "xac_nhan_id", nullable = false)
    public Long confirmationId;

    @Column(name = "giay_to_id", nullable = false)
    public Long documentId;

    @Column(name = "kiem_tra_id", nullable = false)
    public Long checkId;

    @Column(name = "loai_kiem_tra", nullable = false, columnDefinition = "nvarchar(128)")
    public String kind;

}
