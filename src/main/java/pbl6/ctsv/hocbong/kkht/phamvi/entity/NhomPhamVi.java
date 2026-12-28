package pbl6.ctsv.hocbong.kkht.phamvi.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Append-only HB scope snapshot; scalar FKs keep Foundation entities behind its boundary. */
@Entity
@Table(name="kkht_nhom_pham_vi", schema="dbo")
public class NhomPhamVi {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="pham_vi_id", nullable=false)
    private Long phamViId;
    @Column(name="khoa_hoc_id", nullable=true)
    private Long cohortId;
    @Column(name="nganh_quoc_gia_id", nullable=true)
    private Long nationalMajorId;
    @Nationalized
    @Column(name="ma_khoa_snapshot", nullable=true, length=128)
    private String cohortCode;
    @Column(name="don_vi_id",nullable=true)
    private Long facultyId;
    @Nationalized
    @Column(name="ma_don_vi_snapshot",nullable=true,length=128)
    private String facultyCode;
    @Nationalized
    @Column(name="ten_don_vi_snapshot",nullable=true,length=512)
    private String facultyName;
    @Nationalized
    @Column(name="ma_nganh_quoc_gia_snapshot",nullable=true,length=128)
    private String nationalMajorCode;
    @Nationalized
    @Column(name="ten_nganh_quoc_gia_snapshot",nullable=true,length=512)
    private String nationalMajorName;
    @Column(name="nam_tuyen_sinh_snapshot",nullable=true)
    private Integer admissionYear;
    @Nationalized
    @Column(name="ctdt_json",nullable=true,columnDefinition="nvarchar(max)")
    private String programmesJson;
    @Column(name="nhom_ctdt_id", nullable=false) private Long groupId;
    @Column(name="phien_thanh_vien", nullable=false) private Integer membershipRevision;
    @Nationalized @Column(name="ten_nhom_snapshot", nullable=false, length=256) private String groupName;
    public Long getGroupId(){return groupId;} public void setGroupId(Long value){groupId=value;}
    public Integer getMembershipRevision(){return membershipRevision;} public void setMembershipRevision(Integer value){membershipRevision=value;}
    public String getGroupName(){return groupName;} public void setGroupName(String value){groupName=value;}
    public Long getFacultyId(){return facultyId;}
    public void setFacultyId(Long value){this.facultyId=value;}
    public String getFacultyCode(){return facultyCode;}
    public void setFacultyCode(String value){this.facultyCode=value;}
    public String getFacultyName(){return facultyName;}
    public void setFacultyName(String value){this.facultyName=value;}
    public String getNationalMajorCode(){return nationalMajorCode;}
    public void setNationalMajorCode(String value){this.nationalMajorCode=value;}
    public String getNationalMajorName(){return nationalMajorName;}
    public void setNationalMajorName(String value){this.nationalMajorName=value;}
    public Integer getAdmissionYear(){return admissionYear;}
    public void setAdmissionYear(Integer value){this.admissionYear=value;}
    public String getProgrammesJson(){return programmesJson;}
    public void setProgrammesJson(String value){this.programmesJson=value;}
    public Long getId() { return id; }
    public Long getPhamViId() { return phamViId; }
    public void setPhamViId(Long value) { this.phamViId=value; }
    public Long getCohortId() { return cohortId; }
    public void setCohortId(Long value) { this.cohortId=value; }
    public Long getNationalMajorId() { return nationalMajorId; }
    public void setNationalMajorId(Long value) { this.nationalMajorId=value; }
    public String getCohortCode() { return cohortCode; }
    public void setCohortCode(String value) { this.cohortCode=value; }
}
