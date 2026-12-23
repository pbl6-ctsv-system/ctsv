package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "P06Recipient")
@Table(name = "nguoi_nhan_thong_bao", schema = "dbo")
public class IntakeRecipient extends MghpRow {

    @Column(name = "thong_bao_id", nullable = false)
    public Long notificationId;

    @Column(name = "nguoi_dung_id", nullable = false)
    public Long userId;

    @Column(name = "thoi_diem_doc", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime readAt;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

}
