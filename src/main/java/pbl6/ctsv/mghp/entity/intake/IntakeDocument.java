package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity(name = "P06Document")
@Table(name = "mghp_giay_to_ho_so", schema = "dbo")
public class IntakeDocument extends MghpRow {

    @Column(name = "loai_minh_chung_id")
    public Long evidenceTypeId;

    @Column(name = "giay_nguon_id")
    public Long sourceDocumentId;

    @Column(name = "chu_the_minh_chung", columnDefinition = "nvarchar(128)")
    public String evidenceSubject;

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long versionId;

    @Column(name = "giay_to_bat_buoc_id", nullable = false)
    public Long requirementId;

    @Column(name = "ma_minh_chung", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "so_giay_to", columnDefinition = "nvarchar(128)")
    public String documentNumber;

    @Column(name = "don_vi_cap", columnDefinition = "nvarchar(512)")
    public String issuer;

    @Column(name = "ngay_cap")
    public LocalDate issuedOn;

    @Column(name = "ngay_het_han")
    public LocalDate expiresOn;

    @Column(name = "sha256_noi_dung", length = 64)
    public String hash;

    @Column(name = "nguoi_lien_quan_id")
    public Long personId;

    @Column(name = "nguoi_nop_id")
    public Long actorId;

    @Column(name = "thoi_diem_nop", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime submittedAt;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

}
