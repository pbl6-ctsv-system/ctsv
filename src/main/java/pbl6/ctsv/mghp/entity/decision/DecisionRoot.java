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

@Entity(name = "P10Root")
@Table(name = "mghp_quyet_dinh", schema = "dbo")
@DynamicUpdate
public class DecisionRoot extends MghpRow {

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "ma_qd", columnDefinition = "nvarchar(128)")
    public String code;

    @Column(name = "loai_qd", columnDefinition = "nvarchar(128)")
    public String type;

    @Column(name = "don_vi_ban_hanh_id")
    public Long unitId;

    @Column(name = "so_qd", columnDefinition = "nvarchar(128)")
    public String number;

    @Column(name = "ngay_qd")
    public LocalDate date;

    @Column(name = "nguoi_tao_id")
    public Long actor;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
