package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P11Request")
@Table(name = "yeu_cau_ky", schema = "dbo")
@DynamicUpdate
public class SigningRequest extends MghpRow {

    @Column(name = "ma_yeu_cau", columnDefinition = "uniqueidentifier")
    public UUID code;

    @Column(name = "phien_ban_van_ban_id")
    public Long versionId;

    @Column(name = "he_thong_cung_cap_id")
    public Long providerId;

    @Column(name = "che_do_thuc_hien", columnDefinition = "nvarchar(128)")
    public String mode;

    @Column(name = "quy_tac_uy_quyen", columnDefinition = "nvarchar(128)")
    public String authority;

    @Column(name = "van_ban_ben_ngoai_id", columnDefinition = "uniqueidentifier")
    public UUID externalId;

    @Column(name = "danh_muc_ca_id", columnDefinition = "uniqueidentifier")
    public UUID category;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String state;

    @Column(name = "nguoi_yeu_cau_id")
    public Long actor;

    @Column(name = "thoi_diem_yeu_cau")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "thoi_diem_bat_dau")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime startedAt;

    @Column(name = "thoi_diem_hoan_tat")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime completedAt;

    @Column(name = "ma_loi_gan_nhat", columnDefinition = "nvarchar(128)")
    public String error;

    @Column(name = "phien_ban_adapter", columnDefinition = "nvarchar(128)")
    public String adapter;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
