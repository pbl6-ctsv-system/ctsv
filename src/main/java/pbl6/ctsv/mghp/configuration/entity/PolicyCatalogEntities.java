package pbl6.ctsv.mghp.configuration.entity;
import jakarta.persistence.*;import org.hibernate.annotations.Nationalized;
/** Policy management identity; physical typed contents remain the historical source of truth. */
public final class PolicyCatalogEntities {
 @Entity(name="PolicyCatalogRoot") @Table(name="mghp_policy_catalog_root",schema="dbo")
 public static class Root {
  @Id @Column(name="policy_id") public Long id;
  @Nationalized @Column(name="rule_code",nullable=false,length=128) public String ruleCode;
  @Column(name="next_business_number",nullable=false) public int nextBusiness;
  @Column(name="next_physical_number",nullable=false) public int nextPhysical;
  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.BINARY) @Column(name="fence",insertable=false,updatable=false,columnDefinition="rowversion",length=8) public byte[] fence;
  public Root(){}
 }
 @Entity(name="PolicyVersionConfig") @Table(name="mghp_policy_version_config",schema="dbo")
 public static class Version {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(name="policy_id",nullable=false) public Long policyId;
  @Column(name="business_number",nullable=false) public int number;
  @Column(name="current_physical_id",nullable=false) public Long physicalId;
  @Column(name="content_revision",nullable=false) public int revision;
  @Column(name="active",nullable=false) public boolean active;
  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.BINARY) @Column(name="fence",insertable=false,updatable=false,columnDefinition="rowversion",length=8) public byte[] fence;
  public Version(){}
 }
 @Entity(name="PolicyContentRevision") @Table(name="mghp_policy_content_revision",schema="dbo")
 public static class Revision {
  @Id @Column(name="physical_id") public Long physicalId;
  @Column(name="configuration_id",nullable=false) public Long configurationId;
  @Column(name="content_revision",nullable=false) public int revision;
  @Nationalized @Column(name="code_snapshot",nullable=false,length=128) public String code;
  @Nationalized @Column(name="rule_code_snapshot",nullable=false,length=128) public String ruleCode;
  public Revision(){}
 }
 private PolicyCatalogEntities(){}
}
