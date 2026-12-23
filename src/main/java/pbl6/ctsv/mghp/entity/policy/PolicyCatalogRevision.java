package pbl6.ctsv.mghp.entity.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Nationalized;

@Entity(name = "PolicyContentRevision")
@Table(name = "mghp_policy_content_revision", schema = "dbo")
public class PolicyCatalogRevision {

    @Id
    @Column(name = "physical_id")
    public Long physicalId;

    @Column(name = "configuration_id", nullable = false)
    public Long configurationId;

    @Column(name = "content_revision", nullable = false)
    public int revision;

    @Nationalized
    @Column(name = "code_snapshot", nullable = false, length = 128)
    public String code;

    @Nationalized
    @Column(name = "rule_code_snapshot", nullable = false, length = 128)
    public String ruleCode;

    public PolicyCatalogRevision() {
    }

}
