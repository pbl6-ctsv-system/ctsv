package pbl6.ctsv.hocbong.kkht.phamvi.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

/** Append-only HB scope snapshot; scalar FKs keep Foundation entities behind its boundary. */
@Entity
@Table(name="kkht_pham_vi_dot", schema="dbo")
public class PhienPhamViDotXet {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="dot_xet_id", nullable=false)
    private Long dotXetId;
    @Column(name="phien_ban", nullable=false)
    private Integer revision;
    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name="dinh_dang_pham_vi", nullable=false, columnDefinition="tinyint")
    private Byte formatVersion = 1;
    @Nationalized
    @Column(name="cach_chon", nullable=false, length=16)
    private String mode;
    @Column(name="phien_nguon", nullable=false, length=43)
    private String catalogRevision;
    @Column(name="phien_thanh_vien_nguon",nullable=true,length=43)
    private String membershipRevision;
    @Column(name="tao_boi", nullable=false)
    private Long createdBy;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name="tao_luc", nullable=false, columnDefinition="datetimeoffset(7)")
    private OffsetDateTime createdAt;
    public Long getId() { return id; }
    public Long getDotXetId() { return dotXetId; }
    public void setDotXetId(Long value) { this.dotXetId=value; }
    public Integer getRevision() { return revision; }
    public void setRevision(Integer value) { this.revision=value; }
    public Byte getFormatVersion() { return formatVersion; }
    public void setFormatVersion(Byte value) { this.formatVersion=value; }
    public String getMode() { return mode; }
    public void setMode(String value) { this.mode=value; }
    public String getCatalogRevision() { return catalogRevision; }
    public void setCatalogRevision(String value) { this.catalogRevision=value; }
    public String getMembershipRevision() { return membershipRevision; }
    public void setMembershipRevision(String value) { this.membershipRevision=value; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long value) { this.createdBy=value; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime value) { this.createdAt=value; }
}
