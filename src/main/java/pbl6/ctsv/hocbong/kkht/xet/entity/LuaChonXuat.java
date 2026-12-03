package pbl6.ctsv.hocbong.kkht.xet.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
@Entity @Table(name="kkht_lua_chon_xuat",schema="dbo") @Immutable
public class LuaChonXuat {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="dot_xet_id",nullable=false) private long dotXetId;
 @Column(name="lan_xet_id",nullable=false) private long lanXetId;
 @Column(name="phien_ban",nullable=false) private int phienBan;
 @Column(name="nguoi_tao_id",nullable=false) private long nguoiTaoId;
 @JdbcTypeCode(SqlTypes.UUID) @Column(name="request_id",nullable=false,columnDefinition="uniqueidentifier") private UUID requestId;
 @Column(name="request_hash",nullable=false,length=43) private String requestHash;
 @Column(name="result_hash",nullable=false,length=43) private String resultHash;
 @Nationalized @Column(name="result_ids_json",nullable=false,columnDefinition="nvarchar(max)") private String resultIdsJson;
 @Nationalized @Column(name="tong_hop_json",nullable=false,columnDefinition="nvarchar(max)") private String tongHopJson;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 protected LuaChonXuat() {}
 public String getResultIdsJson(){return resultIdsJson;}
 public LuaChonXuat(long round,long run,int version,long actor,UUID request,String hash,String resultHash,String ids,String summary,OffsetDateTime now){dotXetId=round;lanXetId=run;phienBan=version;nguoiTaoId=actor;requestId=request;requestHash=hash;this.resultHash=resultHash;resultIdsJson=ids;tongHopJson=summary;taoLuc=now;}
 public Long getId(){return id;}public long getDotXetId(){return dotXetId;}public long getLanXetId(){return lanXetId;}public int getPhienBan(){return phienBan;}public long getNguoiTaoId(){return nguoiTaoId;}public UUID getRequestId(){return requestId;}public String getRequestHash(){return requestHash;}public String getResultHash(){return resultHash;}public String getTongHopJson(){return tongHopJson;}public OffsetDateTime getTaoLuc(){return taoLuc;}
}
