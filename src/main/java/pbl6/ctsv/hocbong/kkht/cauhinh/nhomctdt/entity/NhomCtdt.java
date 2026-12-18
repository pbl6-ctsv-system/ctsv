package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hb_nhom_ctdt",schema="dbo")
public class NhomCtdt {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Nationalized @Column(name="ten",nullable=false,length=256) private String ten;
 @Column(name="khoa_hoc_id",nullable=false) private long khoaHocId;
 @Column(name="nganh_quoc_gia_id",nullable=true) private Long nganhQuocGiaId;
 @Column(name="don_vi_id",nullable=true) private Long facultyId;
 @Column(name="phien_thanh_vien",nullable=false) private int phienThanhVien=1;
 @Column(name="da_xoa",nullable=false) private boolean daXoa;
 @Column(name="khoa_thanh_vien_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime khoaThanhVienLuc;
 @Column(name="nguoi_tao_id",nullable=false) private long nguoiTaoId;
 @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 @Column(name="sua_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime suaLuc;
 @Column(name="request_id",nullable=false) private UUID requestId;
 @Column(name="request_hash",nullable=false,length=43) private String requestHash;
 @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,columnDefinition="rowversion",insertable=false,updatable=false) private byte[] phienBan;
 protected NhomCtdt(){}
 public NhomCtdt(String name,long cohort,long faculty,long actor,UUID request,String hash,OffsetDateTime now){ten=name;khoaHocId=cohort;facultyId=faculty;nguoiTaoId=actor;requestId=request;requestHash=hash;taoLuc=now;suaLuc=now;}
 public Long getId(){return id;}public String getTen(){return ten;}public long getKhoaHocId(){return khoaHocId;}public Long getNganhQuocGiaId(){return nganhQuocGiaId;}public Long getFacultyId(){return facultyId;}public int getPhienThanhVien(){return phienThanhVien;}public boolean isDaXoa(){return daXoa;}public OffsetDateTime getKhoaThanhVienLuc(){return khoaThanhVienLuc;}public long getNguoiTaoId(){return nguoiTaoId;}public OffsetDateTime getTaoLuc(){return taoLuc;}public OffsetDateTime getSuaLuc(){return suaLuc;}public UUID getRequestId(){return requestId;}public String getRequestHash(){return requestHash;}public byte[] getPhienBan(){return phienBan==null?null:phienBan.clone();}
}
