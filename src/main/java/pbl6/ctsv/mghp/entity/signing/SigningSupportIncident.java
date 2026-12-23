package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

@Entity(name = "SigningIncident")
@Table(name = "mghp_su_co_ky", schema = "dbo")
@DynamicUpdate
public class SigningSupportIncident extends SigningSupportFenced {

    @Column(name = "lan_goi_id")
    public Long attempt;

    @Column(name = "su_kien_loi_id", columnDefinition = "uniqueidentifier")
    public UUID event;

    @Column(name = "du_lieu_loi", columnDefinition = "nvarchar(max)")
    public String snapshot;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(32)")
    public String state;

    @Column(name = "thoi_diem_phat_sinh")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime occurredAt;

    @Column(name = "thoi_diem_cap_nhat")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime updatedAt;

    @Column(name = "nguoi_bat_dau_id")
    public Long startedBy;

    @Column(name = "thoi_diem_bat_dau")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime startedAt;

    @Column(name = "nguoi_ket_thuc_id")
    public Long closedBy;

    @Column(name = "thoi_diem_ket_thuc")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime closedAt;

}
