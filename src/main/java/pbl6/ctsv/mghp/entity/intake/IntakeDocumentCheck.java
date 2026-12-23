package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "P06DocumentCheck")
@Table(name = "mghp_ket_qua_kiem_tra_giay_to", schema = "dbo")
public class IntakeDocumentCheck extends MghpRow {

    @Column(name = "giay_to_ho_so_id")
    public Long documentId;

    @Column(name = "loai_kiem_tra", columnDefinition = "nvarchar(128)")
    public String kind;

    @Column(name = "ket_qua", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "ghi_chu", columnDefinition = "nvarchar(max)")
    public String note;

    @Column(name = "ket_qua_kiem_tra_duoc_thay_the_id")
    public Long previousId;

    @Column(name = "nguoi_thuc_hien_id")
    public Long actorId;

    @Column(name = "thoi_diem_thao_tac", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime checkedAt;

}
