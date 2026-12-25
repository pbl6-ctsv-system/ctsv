package pbl6.ctsv.hocbong.sponsorship.notice.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hbtt_thong_bao",schema="dbo")
public class SponsoredNotice {
    @Column(name="thoi_diem_khoa_rut",columnDefinition="datetimeoffset(7)") private OffsetDateTime withdrawalLockedAt;
    @Column(name="nguoi_khoa_rut") private Long withdrawalLocker;
    public OffsetDateTime getWithdrawalLockedAt(){return withdrawalLockedAt;}
    public void setWithdrawalLockedAt(OffsetDateTime v){withdrawalLockedAt=v;}
    public Long getWithdrawalLocker(){return withdrawalLocker;}
    public void setWithdrawalLocker(Long v){withdrawalLocker=v;}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="nguoi_tao_id",nullable=false) private long creator;
    @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime createdAt;
    @Column(name="sua_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime updatedAt;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="rowversion",nullable=false,length=8,insertable=false,updatable=false,columnDefinition="rowversion") private byte[] rowVersion;
    @Column(name="nha_tai_tro_id",nullable=false) private long sponsorId;
    @Nationalized @Column(name="ten_nha_tai_tro",nullable=false,length=200) private String sponsorName;
    @Nationalized @Column(name="ten_hb",nullable=false,length=200) private String title;
    @Nationalized @Column(name="noi_dung",nullable=false,columnDefinition="nvarchar(max)") private String content;
    @Nationalized @Column(name="dieu_kien_json",nullable=false,columnDefinition="nvarchar(max)") private String conditions;
    @Column(name="nam_hoc",nullable=false,length=9) private String academicYear;
    @Column(name="gia_tri_hb",nullable=false,precision=19,scale=0) private BigDecimal awardAmount;
    @Column(name="nguong_loc_trung",nullable=false,precision=19,scale=0) private BigDecimal annualThreshold;
    @Column(name="form_id",nullable=false) private long formId;
    @Column(name="mo_nhan_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime opensAt;
    @Column(name="han_nop_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime closesAt;
    @Column(name="trang_thai",nullable=false,length=16) private String status;
    @Column(name="dang_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime publishedAt;
    @Column(name="bat_dau_su_dung_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime usedAt;
    public Long getId(){return id;}
    public long getCreator(){return creator;}
    public void setCreator(long value){creator=value;}
    public OffsetDateTime getCreatedAt(){return createdAt;}
    public void setCreatedAt(OffsetDateTime value){createdAt=value;}
    public OffsetDateTime getUpdatedAt(){return updatedAt;}
    public void setUpdatedAt(OffsetDateTime value){updatedAt=value;}
    public byte[] getRowVersion(){return rowVersion;}
    public long getSponsorId(){return sponsorId;}
    public void setSponsorId(long value){sponsorId=value;}
    public String getSponsorName(){return sponsorName;}
    public void setSponsorName(String value){sponsorName=value;}
    public String getTitle(){return title;}
    public void setTitle(String value){title=value;}
    public String getContent(){return content;}
    public void setContent(String value){content=value;}
    public String getConditions(){return conditions;}
    public void setConditions(String value){conditions=value;}
    public String getAcademicYear(){return academicYear;}
    public void setAcademicYear(String value){academicYear=value;}
    public BigDecimal getAwardAmount(){return awardAmount;}
    public void setAwardAmount(BigDecimal value){awardAmount=value;}
    public BigDecimal getAnnualThreshold(){return annualThreshold;}
    public void setAnnualThreshold(BigDecimal value){annualThreshold=value;}
    public long getFormId(){return formId;}
    public void setFormId(long value){formId=value;}
    public OffsetDateTime getOpensAt(){return opensAt;}
    public void setOpensAt(OffsetDateTime value){opensAt=value;}
    public OffsetDateTime getClosesAt(){return closesAt;}
    public void setClosesAt(OffsetDateTime value){closesAt=value;}
    public String getStatus(){return status;}
    public void setStatus(String value){status=value;}
    public OffsetDateTime getPublishedAt(){return publishedAt;}
    public void setPublishedAt(OffsetDateTime value){publishedAt=value;}
    public OffsetDateTime getUsedAt(){return usedAt;}
    public void setUsedAt(OffsetDateTime value){usedAt=value;}
}
