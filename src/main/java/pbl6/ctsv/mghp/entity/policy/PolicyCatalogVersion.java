package pbl6.ctsv.mghp.entity.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity(name = "PolicyVersionConfig")
@Table(name = "mghp_policy_version_config", schema = "dbo")
public class PolicyCatalogVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "policy_id", nullable = false)
    public Long policyId;

    @Column(name = "business_number", nullable = false)
    public int number;

    @Column(name = "current_physical_id", nullable = false)
    public Long physicalId;

    @Column(name = "content_revision", nullable = false)
    public int revision;

    @Column(name = "active", nullable = false)
    public boolean active;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "fence", insertable = false, updatable = false, columnDefinition = "rowversion", length = 8)
    public byte[] fence;

    public PolicyCatalogVersion() {
    }

}
