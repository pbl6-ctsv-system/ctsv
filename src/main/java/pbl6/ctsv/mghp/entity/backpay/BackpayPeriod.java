package pbl6.ctsv.mghp.entity.backpay;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "MghpBackpayPeriod")
@Table(name = "mghp_truy_linh_ky", schema = "dbo")
public class BackpayPeriod extends MghpRow {

    @Column(name = "xac_nhan_id")
    public Long confirmationId;

    @Column(name = "sinh_vien_id")
    public Long studentId;

    @Column(name = "hoc_ky_id")
    public Long semesterId;

    @Column(name = "hoc_phi_nguon_id")
    public Long tuitionId;

    @Column(name = "hoc_phi_da_nop", precision = 28, scale = 10)
    public BigDecimal paid;

    @Column(name = "ty_le_mghp", precision = 12, scale = 9)
    public BigDecimal rate;

    @Column(name = "nguon_hash", columnDefinition = "char(64)")
    public String sourceHash;

    @Column(name = "du_lieu_json", columnDefinition = "nvarchar(max)")
    public String dataJson;

}
