package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "P06SupplementItem")
@Table(name = "mghp_noi_dung_bo_sung", schema = "dbo")
public class IntakeSupplementItem extends MghpRow {

    @Column(name = "nghia_vu_id")
    public Long evidenceDutyId;

    @Column(name = "muc_phien_ban_id")
    public Long contentItemId;

    @Column(name = "cach_phan_hoi", columnDefinition = "nvarchar(32)")
    public String receiptMode;

    @Column(name = "giay_nguon_id")
    public Long sourceDocumentId;

    @Column(name = "xac_nhan_nguon_id")
    public Long sourceConfirmationId;

    @Column(name = "yeu_cau_bo_sung_id", nullable = false)
    public Long supplementId;

    @Column(name = "giay_to_bat_buoc_id")
    public Long requirementId;

    @Column(name = "giay_to_ho_so_id")
    public Long documentId;

    @Column(name = "hoc_ky_ap_dung_id")
    public Long semesterId;

    @Column(name = "danh_gia_dieu_kien_id")
    public Long evaluationId;

    @Column(name = "khoa_truong_khai_bao", columnDefinition = "nvarchar(128)")
    public String declarationField;

    @Column(name = "loai_yeu_cau", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "ly_do", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "giay_to_tra_loi_id")
    public Long responseDocumentId;

    @Column(name = "ket_qua_xu_ly", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "nguoi_xu_ly_id")
    public Long reviewerId;

    @Column(name = "thoi_diem_xu_ly", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime reviewedAt;

}
