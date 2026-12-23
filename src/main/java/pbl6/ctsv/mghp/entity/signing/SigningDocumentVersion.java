package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P11DocumentVersion")
@Table(name = "phien_ban_van_ban", schema = "dbo")
public class SigningDocumentVersion extends MghpRow {

    @Column(name = "van_ban_id")
    public Long documentId;

    @Column(name = "so_phien_ban")
    public Integer revision;

    @Column(name = "tieu_de_tai_thoi_diem_chot", columnDefinition = "nvarchar(512)")
    public String title;

    @Column(name = "tep_goc_id")
    public Long fileId;

    @Column(name = "ma_tham_chieu_nghiep_vu", columnDefinition = "nvarchar(512)")
    public String businessReference;

    @Column(name = "lan_sua_doi_nghiep_vu")
    public Integer businessRevision;

    @Column(name = "sha256_tap_du_lieu", columnDefinition = "varchar(64)")
    public String dataset;

    @Column(name = "trang_thai_noi_dung", columnDefinition = "nvarchar(2000)")
    public String state;

    @Column(name = "nguoi_chot_id")
    public Long lockedBy;

    @Column(name = "thoi_diem_chot")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime lockedAt;

    @Column(name = "nguoi_tao_id")
    public Long actor;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

}
