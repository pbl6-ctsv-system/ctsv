package pbl6.ctsv.mghp.entity.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

@Entity(name = "PolicyCatalogRoot")
@Table(name = "mghp_policy_catalog_root", schema = "dbo")
public class PolicyCatalogRoot {

    @Id
    @Column(name = "policy_id")
    public Long id;

    @Nationalized
    @Column(name = "rule_code", nullable = false, length = 128)
    public String ruleCode;

    @Column(name = "next_business_number", nullable = false)
    public int nextBusiness;

    @Column(name = "next_physical_number", nullable = false)
    public int nextPhysical;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "fence", insertable = false, updatable = false, columnDefinition = "rowversion", length = 8)
    public byte[] fence;

    public PolicyCatalogRoot() {
    }

}
