package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P11Link")
@Table(name = "mghp_lien_ket_phien_ban_van_ban", schema = "dbo")
@DynamicUpdate
public class SigningLink extends MghpRow {

    @Column(name = "loai_van_ban", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "bien_ban_id")
    public Long minutesId;

    @Column(name = "phien_ban_qd_id")
    public Long decisionVersionId;

    @Column(name = "phien_ban_van_ban_dung_chung_id")
    public Long versionId;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String state;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

}
