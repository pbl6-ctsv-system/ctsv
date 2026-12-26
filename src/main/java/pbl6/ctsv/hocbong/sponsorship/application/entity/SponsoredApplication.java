package pbl6.ctsv.hocbong.sponsorship.application.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hbtt_ho_so",schema="dbo")
public class SponsoredApplication {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="thong_bao_tt_id",nullable=false) private long noticeId;
    @Column(name="sinh_vien_id",nullable=false) private long studentId;
    @Column(name="nguoi_nop_id",nullable=false) private long owner;
    @Column(name="form_id",nullable=false) private long formId;
    @Nationalized @Column(name="ma_sv",nullable=false,length=64) private String studentCode;
    @Nationalized @Column(name="ten_hb",nullable=false,length=200) private String title;
    @Column(name="trang_thai",nullable=false,length=16) private String status;
    @Column(name="phien_bo_sung",nullable=false) private int supplementRevision;
    @Column(name="nop_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime submittedAt;
    @Column(name="rut_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime withdrawnAt;
    @Nationalized @Column(name="ly_do_rut",length=2000) private String reason;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="rowversion",length=8,insertable=false,updatable=false,columnDefinition="rowversion") private byte[] rowVersion;
    public Long getId(){return id;}
    public long getNoticeId(){return noticeId;}
    public void setNoticeId(long v){noticeId=v;}
    public long getStudentId(){return studentId;}
    public void setStudentId(long v){studentId=v;}
    public long getOwner(){return owner;}
    public void setOwner(long v){owner=v;}
    public long getFormId(){return formId;}
    public void setFormId(long v){formId=v;}
    public String getStudentCode(){return studentCode;}
    public void setStudentCode(String v){studentCode=v;}
    public String getTitle(){return title;}
    public void setTitle(String v){title=v;}
    public String getStatus(){return status;}
    public int getSupplementRevision(){return supplementRevision;}
    public void advanceSupplement(){supplementRevision=Math.incrementExact(supplementRevision);}
    public void setStatus(String v){status=v;}
    public OffsetDateTime getSubmittedAt(){return submittedAt;}
    public void setSubmittedAt(OffsetDateTime v){submittedAt=v;}
    public OffsetDateTime getWithdrawnAt(){return withdrawnAt;}
    public void setWithdrawnAt(OffsetDateTime v){withdrawnAt=v;}
    public String getReason(){return reason;}
    public void setReason(String v){reason=v;}
    public byte[] getRowVersion(){return rowVersion;}
}
