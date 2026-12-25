package pbl6.ctsv.hocbong.sponsorship.application.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Nationalized;

@Entity @Table(name="hbtt_yeu_cau_bo_sung",schema="dbo")
public class SupplementRequest {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="ho_so_tt_id",nullable=false) private long applicationId;
    @Column(name="lan_nop_can_cu_id",nullable=false) private long baseSubmissionId;
    @Nationalized @Column(name="noi_dung",nullable=false,length=2000) private String content;
    @Column(name="han_bo_sung",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime deadline;
    @Column(name="nguoi_yeu_cau_id",nullable=false) private long requesterId;
    @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime requestedAt;
    @Column(name="trang_thai",nullable=false,length=16) private String status;
    @Column(name="tra_loi_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime respondedAt;
    public Long getId(){return id;}
    public long getApplicationId(){return applicationId;} public void setApplicationId(long v){applicationId=v;}
    public long getBaseSubmissionId(){return baseSubmissionId;} public void setBaseSubmissionId(long v){baseSubmissionId=v;}
    public String getContent(){return content;} public void setContent(String v){content=v;}
    public OffsetDateTime getDeadline(){return deadline;} public void setDeadline(OffsetDateTime v){deadline=v;}
    public long getRequesterId(){return requesterId;} public void setRequesterId(long v){requesterId=v;}
    public OffsetDateTime getRequestedAt(){return requestedAt;} public void setRequestedAt(OffsetDateTime v){requestedAt=v;}
    public String getStatus(){return status;} public void setStatus(String v){status=v;}
    public OffsetDateTime getRespondedAt(){return respondedAt;} public void setRespondedAt(OffsetDateTime v){respondedAt=v;}
}
