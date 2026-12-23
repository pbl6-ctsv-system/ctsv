package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELEvidenceType")
@Table(name = "mghp_loai_minh_chung", schema = "dbo")
public class EvidenceType extends MghpRow {

    @Column(name = "ma", nullable = false, columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "ten", nullable = false, columnDefinition = "nvarchar(512)")
    public String name;

}
