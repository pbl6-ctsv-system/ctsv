package pbl6.ctsv.hocbong.sponsorship.notice.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hbtt_nha_tai_tro",schema="dbo")
public class Sponsor {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="nguoi_tao_id",nullable=false) private long creator;
    @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime createdAt;
    @Column(name="sua_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime updatedAt;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="rowversion",nullable=false,length=8,insertable=false,updatable=false,columnDefinition="rowversion") private byte[] rowVersion;
    @Nationalized @Column(name="ten",nullable=false,length=200) private String name;
    @Nationalized @Column(name="thong_tin_lien_he",nullable=false,length=2000) private String contact;
    @Column(name="dang_su_dung",nullable=false) private boolean active;
    public Long getId(){return id;}
    public long getCreator(){return creator;}
    public void setCreator(long value){creator=value;}
    public OffsetDateTime getCreatedAt(){return createdAt;}
    public void setCreatedAt(OffsetDateTime value){createdAt=value;}
    public OffsetDateTime getUpdatedAt(){return updatedAt;}
    public void setUpdatedAt(OffsetDateTime value){updatedAt=value;}
    public byte[] getRowVersion(){return rowVersion;}
    public String getName(){return name;}
    public void setName(String value){name=value;}
    public String getContact(){return contact;}
    public void setContact(String value){contact=value;}
    public boolean getActive(){return active;}
    public void setActive(boolean value){active=value;}
}
