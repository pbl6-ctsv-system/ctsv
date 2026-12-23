package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity(name = "ELDuty")
@Table(name = "mghp_nghia_vu_minh_chung", schema = "dbo")
public class EvidenceDuty extends EvidenceFenced {

    @Column(name = "xac_nhan_su_dung_id")
    public Long confirmationId;

    @Column(name = "ngu_canh_id", nullable = false)
    public Long contextId;

    @Column(name = "loai_minh_chung_id", nullable = false)
    public Long typeId;

    @Column(name = "giay_to_bat_buoc_id", nullable = false)
    public Long requirementId;

    @Column(name = "chu_the", nullable = false, columnDefinition = "nvarchar(128)")
    public String subject;

    @Column(name = "ly_do", nullable = false, columnDefinition = "nvarchar(4000)")
    public String reason;

    @Column(name = "quy_tac_ap_dung", nullable = false, columnDefinition = "nvarchar(max)")
    public String rules;

    @Column(name = "can_truoc_ngay")
    public LocalDate neededBy;

    @Column(name = "trang_thai", nullable = false, columnDefinition = "nvarchar(32)")
    public String status;

    @Column(name = "nguoi_tao_id", nullable = false)
    public Long actorId;

    @Column(name = "thoi_diem_tao", nullable = false, columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime at;

}
