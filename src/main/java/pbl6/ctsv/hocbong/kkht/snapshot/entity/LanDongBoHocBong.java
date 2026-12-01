package pbl6.ctsv.hocbong.kkht.snapshot.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** HB-owned storage; scalar foreign keys, never an HTTP representation. */
@Entity
@Table(name="hb_lan_dong_bo",schema="dbo")
public class LanDongBoHocBong {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id",nullable=false) private Long id;
    @Column(name="dot_xet_id",nullable=false) private Long dotXetId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="hoc_ky_nguon_id",nullable=false) private Long hocKyNguonId;
    @Column(name="pham_vi_id",nullable=false) private Long phamViId;
    @Column(name="quy_tac_id",nullable=false) private Long quyTacId;
    @Column(name="phien_ban_dau_vao",nullable=false) private Integer inputRevision;
    @Nationalized @Column(name="loai",nullable=false,length=32) private String loai;
    @Nationalized @Column(name="trang_thai",nullable=false,length=32) private String trangThai;
    @Nationalized @Column(name="phien_thanh_vien",nullable=false,length=43) private String phienThanhVien;
    @Nationalized @Column(name="phien_nguon",nullable=false,length=43) private String phienNguon;
    @Nationalized @Column(name="phien_chuan_bi",nullable=true,length=43) private String phienChuanBi;
    @Nationalized @Column(name="ngu_canh_json",nullable=false,columnDefinition="nvarchar(max)") private String nguCanhJson;
    @Nationalized @Column(name="quy_tac_json",nullable=false,columnDefinition="nvarchar(max)") private String quyTacJson;
    @Nationalized @Column(name="etag_dot_xet",nullable=true,length=128) private String roundEtag;
    @Column(name="nguoi_tao_id",nullable=false) private Long nguoiTaoId;
    @JdbcTypeCode(SqlTypes.UUID) @Column(name="ma_yeu_cau",nullable=false,columnDefinition="uniqueidentifier") private UUID requestId;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="bam_yeu_cau",nullable=false,length=32,columnDefinition="binary(32)") private byte[] requestHash;
    @Column(name="so_sinh_vien",nullable=false) private Integer soSinhVien;
    @Column(name="so_hoc_phan",nullable=false) private Integer soHocPhan;
    @Column(name="so_khong_xet",nullable=false) private Integer soKhongXet;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
    @Column(name="snapshot_hoc_vu_id") private Long academicId;
    public Long getAcademicId(){return academicId;}
    public void setAcademicId(Long value){academicId=value;}
    @Column(name="so_hoc_phi",nullable=false) private Integer soHocPhi=0;
    public Integer getSoHocPhi(){return soHocPhi;}
    public void setSoHocPhi(Integer value){soHocPhi=value;}
    @Nationalized @Column(name="nhap_hoc_phi_json",columnDefinition="nvarchar(max)") private String nhapHocPhiJson;
    public String getNhapHocPhiJson(){return nhapHocPhiJson;}
    public void setNhapHocPhiJson(String value){nhapHocPhiJson=value;}
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,columnDefinition="rowversion",insertable=false,updatable=false) private byte[] version;
    public byte[] getVersion(){return version==null?null:version.clone();}
    public Long getId(){return id;}
    public Long getDotXetId(){return dotXetId;}
    public void setDotXetId(Long value){dotXetId=value;}
    public Long getHocKyId(){return hocKyId;}
    public void setHocKyId(Long value){hocKyId=value;}
    public Long getHocKyNguonId(){return hocKyNguonId;}
    public void setHocKyNguonId(Long value){hocKyNguonId=value;}
    public Long getPhamViId(){return phamViId;}
    public void setPhamViId(Long value){phamViId=value;}
    public Long getQuyTacId(){return quyTacId;}
    public void setQuyTacId(Long value){quyTacId=value;}
    public Integer getInputRevision(){return inputRevision;}
    public void setInputRevision(Integer value){inputRevision=value;}
    public String getLoai(){return loai;}
    public void setLoai(String value){loai=value;}
    public String getTrangThai(){return trangThai;}
    public void setTrangThai(String value){trangThai=value;}
    public String getPhienThanhVien(){return phienThanhVien;}
    public void setPhienThanhVien(String value){phienThanhVien=value;}
    public String getPhienNguon(){return phienNguon;}
    public void setPhienNguon(String value){phienNguon=value;}
    public String getPhienChuanBi(){return phienChuanBi;}
    public void setPhienChuanBi(String value){phienChuanBi=value;}
    public String getNguCanhJson(){return nguCanhJson;}
    public void setNguCanhJson(String value){nguCanhJson=value;}
    public String getQuyTacJson(){return quyTacJson;}
    public void setQuyTacJson(String value){quyTacJson=value;}
    public String getRoundEtag(){return roundEtag;}
    public void setRoundEtag(String value){roundEtag=value;}
    public Long getNguoiTaoId(){return nguoiTaoId;}
    public void setNguoiTaoId(Long value){nguoiTaoId=value;}
    public UUID getRequestId(){return requestId;}
    public void setRequestId(UUID value){requestId=value;}
    public byte[] getRequestHash(){return requestHash==null?null:requestHash.clone();}
    public void setRequestHash(byte[] value){requestHash=value==null?null:value.clone();}
    public Integer getSoSinhVien(){return soSinhVien;}
    public void setSoSinhVien(Integer value){soSinhVien=value;}
    public Integer getSoHocPhan(){return soHocPhan;}
    public void setSoHocPhan(Integer value){soHocPhan=value;}
    public Integer getSoKhongXet(){return soKhongXet;}
    public void setSoKhongXet(Integer value){soKhongXet=value;}
    public OffsetDateTime getTaoLuc(){return taoLuc;}
    public void setTaoLuc(OffsetDateTime value){taoLuc=value;}
}
