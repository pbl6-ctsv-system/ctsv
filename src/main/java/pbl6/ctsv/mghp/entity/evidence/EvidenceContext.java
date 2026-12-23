package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "ELContext")
@Table(name = "mghp_ngu_canh_cap_nhat_minh_chung", schema = "dbo")
public class EvidenceContext extends EvidenceFenced {

    @Column(name = "cong_bo_nguon_id")
    public Long publicationId;

    @Column(name = "phien_ban_ho_so_nguon_id")
    public Long sourceSubmissionId;

    @Column(name = "ho_so_id", nullable = false)
    public Long rootId;

    @Column(name = "hoc_ky_id", nullable = false)
    public Long semesterId;

    @Column(name = "ma_pham_vi", nullable = false, columnDefinition = "nvarchar(128)")
    public String scope;

    @Column(name = "phien_ban_chinh_sach_id", nullable = false)
    public Long policyVersionId;

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "ngu_canh_truoc_id")
    public Long previousId;

    @Column(name = "so_vong", nullable = false)
    public Integer sequence;

    @Column(name = "trang_thai", nullable = false, columnDefinition = "nvarchar(32)")
    public String status;

    @Column(name = "nguoi_tao_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
