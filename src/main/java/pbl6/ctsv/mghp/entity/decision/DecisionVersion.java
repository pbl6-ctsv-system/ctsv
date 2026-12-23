package pbl6.ctsv.mghp.entity.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P10Version")
@Table(name = "mghp_phien_ban_qd", schema = "dbo")
@DynamicUpdate
public class DecisionVersion extends MghpRow {

    @Column(name = "quyet_dinh_id")
    public Long rootId;

    @Column(name = "lan_sua_doi")
    public Integer revision;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "giai_doan", columnDefinition = "nvarchar(128)")
    public String stage;

    @Column(name = "phien_ban_truoc_id")
    public Long previousId;

    @Column(name = "ly_do_tao_phien_ban", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "nguoi_tao_id")
    public Long actor;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "nguoi_chot_id")
    public Long lockedBy;

    @Column(name = "thoi_diem_chot")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime lockedAt;

    @Column(name = "sha256_tap_du_lieu", columnDefinition = "varchar(64)")
    public String hash;

    @Column(name = "so_dong")
    public Integer lineCount;

    @Column(name = "ma_qd_luc_chot", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "so_qd_luc_chot", columnDefinition = "nvarchar(128)")
    public String number;

    @Column(name = "ngay_qd_luc_chot")
    public LocalDate date;

    @Column(name = "don_vi_ban_hanh_luc_chot_id")
    public Long unitId;

    @Column(name = "sha256_nguon", columnDefinition = "varchar(64)")
    public String sourceHash;

    @Column(name = "thoi_diem_dong_xet_nguon")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime reviewClosedAt;

    @Column(name = "sha256_lenh_hop", columnDefinition = "varchar(64)")
    public String meetingHash;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
