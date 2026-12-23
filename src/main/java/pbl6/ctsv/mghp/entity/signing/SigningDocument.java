package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P11Document")
@Table(name = "van_ban", schema = "dbo")
public class SigningDocument extends MghpRow {

    @Column(name = "ma_van_ban", columnDefinition = "uniqueidentifier")
    public UUID code;

    @Column(name = "ma_phan_he", columnDefinition = "nvarchar(128)")
    public String module;

    @Column(name = "loai_van_ban", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "tieu_de", columnDefinition = "nvarchar(512)")
    public String title;

    @Column(name = "nguoi_tao_id")
    public Long actor;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

}
