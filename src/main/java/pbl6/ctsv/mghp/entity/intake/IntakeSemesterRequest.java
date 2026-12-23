package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity(name = "P06SemesterRequest")
@Table(name = "mghp_hoc_ky_de_nghi", schema = "dbo")
public class IntakeSemesterRequest extends MghpRow {

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long versionId;

    @Column(name = "hoc_ky_id", nullable = false)
    public Long semesterId;

    @Column(name = "phien_ban_chinh_sach_id", nullable = false)
    public Long policyVersionId;

    @Column(name = "loai_de_nghi", columnDefinition = "nvarchar(128)")
    public String requestType;

    @Column(name = "ghi_chu", columnDefinition = "nvarchar(max)")
    public String note;

}
