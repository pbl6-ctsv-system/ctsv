package pbl6.ctsv.mghp.entity.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P10Minutes")
@Table(name = "mghp_bien_ban", schema = "dbo")
@DynamicUpdate
public class DecisionMinutes extends MghpRow {

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "ma_bb", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "so_tham_chieu", columnDefinition = "nvarchar(512)")
    public String reference;

    @Column(name = "thoi_diem_hop")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime meetingAt;

    @Column(name = "dia_diem", columnDefinition = "nvarchar(512)")
    public String place;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "nguoi_tao_id")
    public Long actor;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "phien_ban_qd_nguon_id")
    public Long versionId;

    @Column(name = "sha256_ds_hop", columnDefinition = "varchar(64)")
    public String hash;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
