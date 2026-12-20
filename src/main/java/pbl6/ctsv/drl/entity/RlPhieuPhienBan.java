package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "`RLPhieuPhienBan`", schema = "dbo")
public class RlPhieuPhienBan extends DrlAggregateVersion {
    @Id
    @Column(name = "`PhieuID`", nullable = false)
    private Long phieuId;

    protected RlPhieuPhienBan() {}

    public Long getPhieuId() {
        return phieuId;
    }
}
