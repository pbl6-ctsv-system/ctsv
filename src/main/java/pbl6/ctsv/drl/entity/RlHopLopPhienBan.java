package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "`RLHopLopPhienBan`", schema = "dbo")
public class RlHopLopPhienBan extends DrlAggregateVersion {
    @Id
    @Column(name = "`HopLopID`", nullable = false)
    private Long hopLopId;

    protected RlHopLopPhienBan() {}

    public Long getHopLopId() {
        return hopLopId;
    }
}
