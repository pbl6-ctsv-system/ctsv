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
    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name="dinh_dang_pham_vi", nullable=false, columnDefinition="tinyint")
    private Byte formatVersion = 1;
    @Column(name="nganh_noi_bo_id", nullable=true)
    private Long majorId;
    @Column(name="nganh_quoc_gia_id", nullable=true)
    private Long nationalMajorId;
    @Column(name="chuong_trinh_dao_tao_id", nullable=true)
    private Long programId;
    @Nationalized
    @Column(name="ma_khoa_snapshot", nullable=true, length=128)
    private String cohortCode;
    @Nationalized
    @Column(name="ma_nganh_snapshot", nullable=true, length=128)
    private String majorCode;
    @Nationalized
    @Column(name="ten_nganh_snapshot", nullable=true, length=512)
    private String majorName;
    @Nationalized
    @Column(name="ma_ctdt_snapshot", nullable=true, length=128)
    private String programCode;
    @Nationalized
    @Column(name="ten_ctdt_snapshot", nullable=true, length=512)
    private String programName;
    @Nationalized
    @Column(name="loai_ctdt_snapshot",nullable=true,length=2)
    private String programType;
    @Column(name="hoc_ky_bat_dau_ctdt_id",nullable=true)
    private Long programStartSemesterId;
    @Column(name="ma_ky_bat_dau_ctdt_snapshot",nullable=true,length=4)
    private String programStartSemesterCode;
    @Column(name="so_sv_nguon", nullable=true)
    private Integer studentCount;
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
    @Column(name="nhom_ctdt_id") private Long groupId;
    @Column(name="phien_thanh_vien") private Integer membershipRevision;
    @Nationalized @Column(name="ten_nhom_snapshot",length=256) private String groupName;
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
    public Byte getFormatVersion() { return formatVersion; }
    public void setFormatVersion(Byte value) { this.formatVersion=value; }
    public Long getMajorId() { return majorId; }
    public void setMajorId(Long value) { this.majorId=value; }
    public Long getNationalMajorId() { return nationalMajorId; }
    public void setNationalMajorId(Long value) { this.nationalMajorId=value; }
    public Long getProgramId() { return programId; }
    public void setProgramId(Long value) { this.programId=value; }
    public String getCohortCode() { return cohortCode; }
    public void setCohortCode(String value) { this.cohortCode=value; }
    public String getMajorCode() { return majorCode; }
    public void setMajorCode(String value) { this.majorCode=value; }
    public String getMajorName() { return majorName; }
    public void setMajorName(String value) { this.majorName=value; }
    public String getProgramCode() { return programCode; }
    public void setProgramCode(String value) { this.programCode=value; }
    public String getProgramName() { return programName; }
    public void setProgramName(String value) { this.programName=value; }
    public String getProgramType() { return programType; }
    public void setProgramType(String value) { this.programType=value; }
    public Long getProgramStartSemesterId() { return programStartSemesterId; }
    public void setProgramStartSemesterId(Long value) { this.programStartSemesterId=value; }
    public String getProgramStartSemesterCode() { return programStartSemesterCode; }
    public void setProgramStartSemesterCode(String value) { this.programStartSemesterCode=value; }
    public Integer getStudentCount() { return studentCount; }
    public void setStudentCount(Integer value) { this.studentCount=value; }
}
