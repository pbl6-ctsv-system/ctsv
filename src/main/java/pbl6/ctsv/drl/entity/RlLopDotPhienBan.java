package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "`RLLopDotPhienBan`", schema = "dbo")
public class RlLopDotPhienBan extends DrlAggregateVersion {
    @Id
    @Column(name = "`LopDotID`", nullable = false)
    private Long lopDotId;

    protected RlLopDotPhienBan() {}

    public Long getLopDotId() {
        return lopDotId;
    }
}
