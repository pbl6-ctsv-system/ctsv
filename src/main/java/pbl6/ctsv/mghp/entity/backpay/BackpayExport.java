package pbl6.ctsv.mghp.entity.backpay;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "MghpBackpayExport")
@Table(name = "mghp_truy_linh_lan_xuat", schema = "dbo")
public class BackpayExport extends MghpRow {

    @Column(name = "ma_lan_xuat", columnDefinition = "nvarchar(64)")
    public String code;

    @Column(name = "ma_thao_tac")
    public UUID operationId;

    @Column(name = "dot_xet_id")
    public Long roundId;

    @Column(name = "nguoi_xuat_id")
    public Long actorId;

    @Column(name = "thoi_diem_xuat", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime exportedAt;

    @Column(name = "yeu_cau_hash", columnDefinition = "char(64)")
    public String requestHash;

    @Column(name = "du_lieu_hash", columnDefinition = "char(64)")
    public String dataHash;

    @Column(name = "du_lieu_json", columnDefinition = "nvarchar(max)")
    public String dataJson;

}
