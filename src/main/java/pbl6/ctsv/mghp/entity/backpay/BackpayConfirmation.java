package pbl6.ctsv.mghp.entity.backpay;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "MghpBackpayConfirmation")
@Table(name = "mghp_truy_linh_xac_nhan", schema = "dbo")
public class BackpayConfirmation extends MghpRow {

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "ghi_chu", columnDefinition = "nvarchar(2000)")
    public String note;

    @Column(name = "lan_sua_doi")
    public Integer revision;

    @Column(name = "nguon_hash", columnDefinition = "char(64)")
    public String sourceHash;

    @Column(name = "lua_chon_hash", columnDefinition = "char(64)")
    public String selectionHash;

    @Column(name = "nguon_json", columnDefinition = "nvarchar(max)")
    public String sourceJson;

    @Column(name = "nguoi_xac_nhan_id")
    public Long actorId;

    @Column(name = "thoi_diem_xac_nhan", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime confirmedAt;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    public byte[] version;

}
