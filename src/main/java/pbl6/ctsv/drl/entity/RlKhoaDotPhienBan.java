package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "`RLKhoaDotPhienBan`", schema = "dbo")
public class RlKhoaDotPhienBan extends DrlAggregateVersion {
    @Id
    @Column(name = "`KhoaDotID`", nullable = false)
    private Long khoaDotId;

    protected RlKhoaDotPhienBan() {}

    public Long getKhoaDotId() {
        return khoaDotId;
    }
}
