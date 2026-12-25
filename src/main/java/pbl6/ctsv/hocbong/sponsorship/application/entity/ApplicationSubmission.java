package pbl6.ctsv.hocbong.sponsorship.application.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hbtt_lan_nop_ho_so",schema="dbo")
public class ApplicationSubmission {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="ho_so_tt_id",nullable=false) private long applicationId;
    @Column(name="lan_nop",nullable=false) private int number;
    @Column(name="yeu_cau_bo_sung_id") private Long requestId;
    @Column(name="form_id",nullable=false) private long formId;
    @Nationalized @Column(name="cau_tra_loi_json",nullable=false,columnDefinition="nvarchar(max)") private String answers;
    @Nationalized @Column(name="anh_chup_lop_khoa",nullable=false,columnDefinition="nvarchar(max)") private String profile;
    @Nationalized @Column(name="can_cu_json",nullable=false,columnDefinition="nvarchar(max)") private String basis;
    @Column(name="nop_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime submittedAt;
    public Long getId(){return id;}
    public long getApplicationId(){return applicationId;}
    public void setApplicationId(long v){applicationId=v;}
    public int getNumber(){return number;}
    public Long getRequestId(){return requestId;}
    public void setRequestId(Long v){requestId=v;}
    public void setNumber(int v){number=v;}
    public long getFormId(){return formId;}
    public void setFormId(long v){formId=v;}
    public String getAnswers(){return answers;}
    public void setAnswers(String v){answers=v;}
    public String getProfile(){return profile;}
    public void setProfile(String v){profile=v;}
    public String getBasis(){return basis;}
    public void setBasis(String v){basis=v;}
    public OffsetDateTime getSubmittedAt(){return submittedAt;}
    public void setSubmittedAt(OffsetDateTime v){submittedAt=v;}
}
