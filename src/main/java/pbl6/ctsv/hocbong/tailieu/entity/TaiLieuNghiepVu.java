package pbl6.ctsv.hocbong.tailieu.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;
@Entity(name="TaiLieuNghiepVu") @jakarta.persistence.Table(name="hb_tai_lieu_nghiep_vu",schema="dbo")
public class TaiLieuNghiepVu {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="van_ban_id",nullable=false) private Long vanBanId;
 @Column(name="dot_xet_id",nullable=false) private Long dotXetId;
 @Column(name="lan_xet_id",nullable=false) private Long lanXetId;
 @Column(name="pham_vi_id",nullable=false) private Long phamViId;
 @Column(name="phien_ket_qua_id") private Long phienKetQuaId;
 @Nationalized @Column(name="loai_tai_lieu",nullable=false,length=32) private String loaiTaiLieu;
 @Nationalized @Column(name="loai_pham_vi",nullable=false,length=32) private String loaiPhamVi;
 @Column(name="nhom_pham_vi_id") private Long nhomPhamViId;
 @Column(name="nganh_quoc_gia_id") private Long nganhQuocGiaId;
 @Column(name="chuong_trinh_dao_tao_id") private Long chuongTrinhId;
 @Nationalized @Column(name="trang_thai",nullable=false,length=16) private String trangThai;
 @Column(name="nguoi_tao_id",nullable=false) private Long nguoiTaoId;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="cap_nhat_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime capNhatLuc;
 @JdbcTypeCode(SqlTypes.UUID) @Column(name="ma_lenh_tao",nullable=false,columnDefinition="uniqueidentifier") private UUID requestId;
 @JdbcTypeCode(SqlTypes.BINARY) @Column(name="bam_lenh_tao",nullable=false,length=32,columnDefinition="binary(32)") private byte[] requestHash;
 @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,insertable=false,updatable=false) private byte[] phienBanKyThuat;
 public TaiLieuNghiepVu(){}
 public Long getId(){return id;}
 public Long getVanBanId(){return vanBanId;}
 public void setVanBanId(Long value){vanBanId=value;}
 public Long getDotXetId(){return dotXetId;}
 public void setDotXetId(Long value){dotXetId=value;}
 public Long getLanXetId(){return lanXetId;}
 public void setLanXetId(Long value){lanXetId=value;}
 public Long getPhamViId(){return phamViId;}
 public void setPhamViId(Long value){phamViId=value;}
 public String getLoaiTaiLieu(){return loaiTaiLieu;}
 public void setLoaiTaiLieu(String value){loaiTaiLieu=value;}
 public String getLoaiPhamVi(){return loaiPhamVi;}
 public void setLoaiPhamVi(String value){loaiPhamVi=value;}
 public Long getNhomPhamViId(){return nhomPhamViId;}
 public void setNhomPhamViId(Long value){nhomPhamViId=value;}
 public Long getNganhQuocGiaId(){return nganhQuocGiaId;}
 public void setNganhQuocGiaId(Long value){nganhQuocGiaId=value;}
 public Long getChuongTrinhId(){return chuongTrinhId;}
 public void setChuongTrinhId(Long value){chuongTrinhId=value;}
 public String getTrangThai(){return trangThai;}
 public void setTrangThai(String value){trangThai=value;}
 public Long getNguoiTaoId(){return nguoiTaoId;}
 public void setNguoiTaoId(Long value){nguoiTaoId=value;}
 public OffsetDateTime getTaoLuc(){return taoLuc;}
 public void setTaoLuc(OffsetDateTime value){taoLuc=value;}
 public OffsetDateTime getCapNhatLuc(){return capNhatLuc;}
 public void setCapNhatLuc(OffsetDateTime value){capNhatLuc=value;}
 public UUID getRequestId(){return requestId;}
 public void setRequestId(UUID value){requestId=value;}
 public byte[] getRequestHash(){return requestHash;}
 public void setRequestHash(byte[] value){requestHash=value;}
 public byte[] getPhienBanKyThuat(){return phienBanKyThuat;}
 public Long getPhienKetQuaId(){return phienKetQuaId;}
 public void setPhienKetQuaId(Long value){phienKetQuaId=value;}
}
