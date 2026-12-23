package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "SigningCertificateHistory")
@Table(name = "mghp_chung_thu_lich_su", schema = "dbo")
public class SigningSupportCertificateHistory extends MghpRow {

    @Column(name = "theo_doi_id")
    public Long certificate;

    @Column(name = "loai", columnDefinition = "nvarchar(32)")
    public String kind;

    @Column(name = "noi_dung", columnDefinition = "nvarchar(2000)")
    public String text;

    @Column(name = "tham_chieu", columnDefinition = "nvarchar(200)")
    public String reference;

    @Column(name = "quan_sat", columnDefinition = "nvarchar(max)")
    public String observation;

    @Column(name = "nguoi_thao_tac_id")
    public Long actor;

    @Column(name = "thoi_diem")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
