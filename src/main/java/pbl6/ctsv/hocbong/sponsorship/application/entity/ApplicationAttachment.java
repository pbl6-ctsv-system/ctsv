package pbl6.ctsv.hocbong.sponsorship.application.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hbtt_tep_ho_so",schema="dbo")
public class ApplicationAttachment {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="lan_nop_id",nullable=false) private long submissionId;
    @Column(name="ma_truong_form",nullable=false,length=64) private String fieldCode;
    @Column(name="tep_id",nullable=false) private long fileId;
    public Long getId(){return id;}
    public long getSubmissionId(){return submissionId;}
    public void setSubmissionId(long v){submissionId=v;}
    public String getFieldCode(){return fieldCode;}
    public void setFieldCode(String v){fieldCode=v;}
    public long getFileId(){return fileId;}
    public void setFileId(long v){fileId=v;}
}
