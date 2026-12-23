package pbl6.ctsv.mghp.entity.publication;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P12Publication")
@Table(name = "mghp_cong_bo", schema = "dbo")
public class Publication extends MghpRow {

    @Column(name = "phien_ban_qd_id")
    public Long versionId;

    @Column(name = "thong_bao_id")
    public Long notificationId;

    @Column(name = "nguoi_cong_bo_id")
    public Long actor;

    @Column(name = "thoi_diem_cong_bo")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime publishedAt;

    @Column(name = "ma_cong_bo", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "sha256_tap_du_lieu", columnDefinition = "varchar(64)")
    public String hash;

    @Column(name = "ghi_chu_cong_khai", columnDefinition = "nvarchar(max)")
    public String note;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "tep_bb_da_ky_id")
    public Long minutesFile;

    @Column(name = "tep_qd_da_ky_id")
    public Long decisionFile;

    @Column(name = "sha256_pdf_bb", columnDefinition = "varchar(64)")
    public String minutesHash;

    @Column(name = "sha256_pdf_qd", columnDefinition = "varchar(64)")
    public String decisionHash;

}
