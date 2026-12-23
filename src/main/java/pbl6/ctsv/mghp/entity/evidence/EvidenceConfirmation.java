package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "ELConfirmation")
@Table(name = "mghp_xac_nhan_minh_chung", schema = "dbo")
public class EvidenceConfirmation extends MghpRow {

    @Column(name = "nghia_vu_id")
    public Long dutyId;

    @Column(name = "da_hoan_tat", nullable = false)
    public Boolean finalized;

    @Column(name = "giay_to_id", nullable = false)
    public Long documentId;

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long submissionId;

    @Column(name = "loai_minh_chung_id", nullable = false)
    public Long typeId;

    @Column(name = "chu_the", nullable = false, columnDefinition = "nvarchar(128)")
    public String subject;

    @Column(name = "ngu_canh_id", nullable = false)
    public Long contextId;

    @Column(name = "muc_bo_sung_id")
    public Long itemId;

    @Column(name = "ket_qua", nullable = false, columnDefinition = "nvarchar(32)")
    public String result;

    @Column(name = "ly_do", columnDefinition = "nvarchar(4000)")
    public String reason;

    @Column(name = "loai_thoi_han", nullable = false, columnDefinition = "nvarchar(32)")
    public String expiryKind;

    @Column(name = "ngay_cap")
    public LocalDate issuedOn;

    @Column(name = "ngay_het_han")
    public LocalDate expiresOn;

    @Column(name = "chung_minh_tu")
    public LocalDate proofFrom;

    @Column(name = "chung_minh_den")
    public LocalDate proofUntil;

    @Column(name = "quy_tac_ap_dung", nullable = false, columnDefinition = "nvarchar(max)")
    public String rules;

    @Column(name = "xac_nhan_nguon_id")
    public Long sourceId;

    @Column(name = "thay_the_id")
    public Long previousId;

    @Column(name = "nguoi_xac_nhan_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_xac_nhan", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
