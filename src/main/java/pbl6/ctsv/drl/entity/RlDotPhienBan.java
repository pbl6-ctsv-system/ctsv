package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "`RLDotPhienBan`", schema = "dbo")
public class RlDotPhienBan extends DrlAggregateVersion {
    @Id
    @Column(name = "`DotID`", nullable = false)
    private Long dotId;

    protected RlDotPhienBan() {}

    public Long getDotId() {
        return dotId;
    }
}
