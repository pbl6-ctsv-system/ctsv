package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "SigningIncidentHistory")
@Table(name = "mghp_su_co_ky_lich_su", schema = "dbo")
public class SigningSupportIncidentHistory extends MghpRow {

    @Column(name = "su_co_id")
    public Long incident;

    @Column(name = "su_kien_id", columnDefinition = "uniqueidentifier")
    public UUID event;

    @Column(name = "loai", columnDefinition = "nvarchar(32)")
    public String kind;

    @Column(name = "noi_dung", columnDefinition = "nvarchar(2000)")
    public String text;

    @Column(name = "tham_chieu", columnDefinition = "nvarchar(200)")
    public String reference;

    @Column(name = "du_lieu_loi", columnDefinition = "nvarchar(max)")
    public String snapshot;

    @Column(name = "nguoi_thao_tac_id")
    public Long actor;

    @Column(name = "thoi_diem")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
