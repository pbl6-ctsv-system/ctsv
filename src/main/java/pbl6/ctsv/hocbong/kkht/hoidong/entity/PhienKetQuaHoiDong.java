package pbl6.ctsv.hocbong.kkht.hoidong.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="hb_phien_ket_qua_hoi_dong",schema="dbo") @Immutable
public class PhienKetQuaHoiDong {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="dot_xet_id",nullable=false) private long dotXetId;
 @Column(name="lan_xet_kkht_id",nullable=false) private long lanXetId;
 @Column(name="generation",nullable=false) private long generation;
 @Column(name="hoc_ky_id",nullable=false) private long hocKyId;
 @Column(name="pham_vi_id",nullable=false) private long phamViId;
 @Column(name="phien_ban",nullable=false) private int phienBan;
 @Column(name="phien_truoc_id") private Long phienTruocId;
 @Column(name="ban_xuat_truoc_hop_id") private Long banXuatId;
 @Column(name="result_hash",nullable=false,length=43) private String resultHash;
 @Column(name="che_do_chon",nullable=false,length=16) private String cheDoChon;
 @Column(name="trang_thai",nullable=false,length=16) private String trangThai;
 @Column(name="nguoi_nhap_id",nullable=false) private long nguoiNhapId;
 @JdbcTypeCode(SqlTypes.UUID) @Column(name="ma_lenh",nullable=false,columnDefinition="uniqueidentifier") private UUID maLenh;
 @Column(name="bam_lenh",nullable=false,length=43) private String bamLenh;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 @Column(name="so_sv",nullable=false) private int soSinhVien;
 @Column(name="hoan_tat",nullable=false) private boolean hoanTat;
 @Column(name="bam_tap_du_lieu",length=64) private String bamTapDuLieu;
 protected PhienKetQuaHoiDong(){}
 public PhienKetQuaHoiDong(long round,long run,long gen,long term,long scope,int number,Long parent,Long exported,String resultHash,String mode,long actor,UUID key,String hash,OffsetDateTime now,int count){dotXetId=round;lanXetId=run;generation=gen;hocKyId=term;phamViId=scope;phienBan=number;phienTruocId=parent;banXuatId=exported;this.resultHash=resultHash;cheDoChon=mode;trangThai="draft";nguoiNhapId=actor;maLenh=key;bamLenh=hash;taoLuc=now;soSinhVien=count;}
 public Long getId(){return id;}public long getDotXetId(){return dotXetId;}public long getLanXetId(){return lanXetId;}public long getGeneration(){return generation;}public long getHocKyId(){return hocKyId;}public long getPhamViId(){return phamViId;}public int getPhienBan(){return phienBan;}public Long getPhienTruocId(){return phienTruocId;}public Long getBanXuatId(){return banXuatId;}public String getResultHash(){return resultHash;}public String getCheDoChon(){return cheDoChon;}public String getTrangThai(){return trangThai;}public long getNguoiNhapId(){return nguoiNhapId;}public UUID getMaLenh(){return maLenh;}public String getBamLenh(){return bamLenh;}public OffsetDateTime getTaoLuc(){return taoLuc;}public int getSoSinhVien(){return soSinhVien;}public boolean isHoanTat(){return hoanTat;}public String getBamTapDuLieu(){return bamTapDuLieu;}
}
