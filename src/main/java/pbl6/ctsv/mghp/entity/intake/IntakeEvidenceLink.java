package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity(name = "P06EvidenceLink")
@Table(name = "mghp_tep_minh_chung", schema = "dbo")
public class IntakeEvidenceLink extends MghpRow {

    @Column(name = "giay_to_ho_so_id", nullable = false)
    public Long documentId;

    @Column(name = "tep_dinh_kem_id", nullable = false)
    public Long fileId;

}
