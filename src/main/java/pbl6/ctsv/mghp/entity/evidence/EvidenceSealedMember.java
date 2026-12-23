package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELSealedMember")
@Table(name = "mghp_thanh_phan_nguon_chot", schema = "dbo")
public class EvidenceSealedMember extends MghpRow {

    @Column(name = "nguon_chot_id", nullable = false)
    public Long sourceId;

    @Column(name = "danh_gia_id", nullable = false)
    public Long evaluationId;

    @Column(name = "ngu_canh_id")
    public Long contextId;

    @Column(name = "xac_nhan_id")
    public Long confirmationId;

    @Column(name = "giay_to_id")
    public Long documentId;

    @Column(name = "du_lieu_nguon", nullable = false, columnDefinition = "nvarchar(max)")
    public String payload;

    @Column(name = "sha256", nullable = false, columnDefinition = "char(64)")
    public String hash;

}
