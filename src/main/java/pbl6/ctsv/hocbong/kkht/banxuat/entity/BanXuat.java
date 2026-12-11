package pbl6.ctsv.hocbong.kkht.banxuat.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** Internal immutable receipt. All student/group/financial content remains in the referenced versions. */
@Entity @Table(name="hb_ban_xuat",schema="dbo") @Immutable
public class BanXuat {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="lan_xet_id",nullable=false) private long lanXetId;
 @Column(name="lua_chon_xuat_id",nullable=false) private long luaChonXuatId;
 @Column(name="phien_mau",nullable=false,length=40) private String phienMau;
 @Column(name="nguoi_tao_id",nullable=false) private long nguoiTaoId;
 @JdbcTypeCode(SqlTypes.UUID) @Column(name="request_id",nullable=false,columnDefinition="uniqueidentifier") private UUID requestId;
 @Column(name="request_hash",nullable=false,length=43) private String requestHash;
 @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
 protected BanXuat() {}
 public BanXuat(long run,long selection,String template,long actor,UUID request,String hash,OffsetDateTime now){lanXetId=run;luaChonXuatId=selection;phienMau=template;nguoiTaoId=actor;requestId=request;requestHash=hash;taoLuc=now;}
 public Long getId(){return id;} public long getLanXetId(){return lanXetId;} public long getLuaChonXuatId(){return luaChonXuatId;}
 public String getPhienMau(){return phienMau;} public long getNguoiTaoId(){return nguoiTaoId;} public UUID getRequestId(){return requestId;}
 public String getRequestHash(){return requestHash;} public OffsetDateTime getTaoLuc(){return taoLuc;}
}
