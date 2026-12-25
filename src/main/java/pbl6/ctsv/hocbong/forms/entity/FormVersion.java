package pbl6.ctsv.hocbong.forms.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hb_form_phien_ban", schema="dbo")
public class FormVersion {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="ma_form", nullable=false, length=64) private String code;
    @Column(name="loai_form", nullable=false, length=32) private String kind;
    @Nationalized @Column(name="ten", nullable=false, length=200) private String name;
    @Column(name="phien_ban", nullable=false) private int number;
    @Column(name="phien_cha_id") private Long parentId;
    @Column(name="trang_thai", nullable=false, length=16) private String status;
    @Nationalized @Column(name="dinh_nghia_truong_json", nullable=false, columnDefinition="nvarchar(max)") private String definition;
    @Nationalized @Column(name="quy_tac_kiem_tra_json", nullable=false, columnDefinition="nvarchar(max)") private String rules;
    @Column(name="nguoi_tao_id", nullable=false) private long creator;
    @Column(name="tao_luc", nullable=false, columnDefinition="datetimeoffset(7)") private OffsetDateTime createdAt;
    @Column(name="sua_luc", nullable=false, columnDefinition="datetimeoffset(7)") private OffsetDateTime updatedAt;
    @Column(name="nguoi_phat_hanh_id") private Long releaser;
    @Column(name="phat_hanh_luc", columnDefinition="datetimeoffset(7)") private OffsetDateTime releasedAt;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="rowversion", nullable=false, length=8, insertable=false, updatable=false, columnDefinition="rowversion") private byte[] rowVersion;
    public Long getId(){return id;}
    public String getCode(){return code;} public void setCode(String v){code=v;}
    public String getKind(){return kind;} public void setKind(String v){kind=v;}
    public String getName(){return name;} public void setName(String v){name=v;}
    public int getNumber(){return number;} public void setNumber(int v){number=v;}
    public Long getParentId(){return parentId;} public void setParentId(Long v){parentId=v;}
    public String getStatus(){return status;} public void setStatus(String v){status=v;}
    public String getDefinition(){return definition;} public void setDefinition(String v){definition=v;}
    public String getRules(){return rules;} public void setRules(String v){rules=v;}
    public long getCreator(){return creator;} public void setCreator(long v){creator=v;}
    public OffsetDateTime getCreatedAt(){return createdAt;} public void setCreatedAt(OffsetDateTime v){createdAt=v;}
    public OffsetDateTime getUpdatedAt(){return updatedAt;} public void setUpdatedAt(OffsetDateTime v){updatedAt=v;}
    public Long getReleaser(){return releaser;} public void setReleaser(Long v){releaser=v;}
    public OffsetDateTime getReleasedAt(){return releasedAt;} public void setReleasedAt(OffsetDateTime v){releasedAt=v;}
    public byte[] getRowVersion(){return rowVersion;}
}
