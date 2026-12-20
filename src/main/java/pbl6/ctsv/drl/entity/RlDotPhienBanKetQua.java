package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Result revision managed separately from the round's aggregate version. */
@Entity
@Table(name = "`RLDotPhienBanKetQua`", schema = "dbo")
public class RlDotPhienBanKetQua {
    @Id
    @Column(name = "`DotID`", nullable = false)
    private Long dotId;

    @Column(name = "`PhienBanKetQua`", nullable = false)
    private Long phienBanKetQua;

    protected RlDotPhienBanKetQua() {}

    public RlDotPhienBanKetQua(long dotId) {
        this.dotId = dotId;
        this.phienBanKetQua = 0L;
    }

    public Long getDotId() {
        return dotId;
    }

    public Long getPhienBanKetQua() {
        return phienBanKetQua;
    }
}
