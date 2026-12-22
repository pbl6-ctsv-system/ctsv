package pbl6.ctsv.hocbong.kkht.kysobienban;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

/** HB-owned persistence. IDs of shared files/users/reviews remain scalar foreign keys. */
public final class KyBienBanEntities {
    private KyBienBanEntities() {}
    @Entity(name="HbKyBienBan") @Table(name="hb_ky_bien_ban",schema="dbo")
    public static class Request {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
        @Column(name="kiem_tra_id",nullable=false) long review;
        @Column(name="category_id",nullable=false,columnDefinition="uniqueidentifier") UUID category;
        @Column(name="che_do",nullable=false,length=8) String mode;
        @Column(name="nguoi_tao_id",nullable=false) long actor;
        @Column(name="ma_lenh_tao",nullable=false,columnDefinition="uniqueidentifier") UUID key;
        @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime created;
        @Column(name="cap_nhat_luc",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime updated;
        @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,columnDefinition="rowversion",insertable=false,updatable=false) byte[] version;
        public Request() {}
    }
    @Entity(name="HbBuocKyBienBan") @Table(name="hb_buoc_ky_bien_ban",schema="dbo")
    public static class Step {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
        @Column(name="yeu_cau_id",nullable=false) long request;
        @Column(name="thu_tu",nullable=false) int order;
        @Column(name="vai_tro",nullable=false,length=32) String role;
        @Column(name="email_ca",nullable=false,length=254) String email;
        @Column(name="trang_thai",nullable=false,length=24) String phase;
        @Column(name="nguoi_ky_id") Long actor;
        @Column(name="vai_tro_id") Long roleId;
        @Nationalized @Column(name="account_issuer",length=512) String issuer;
        @Column(name="account_id",columnDefinition="uniqueidentifier") UUID account;
        @Column(name="token_version") Long tokenVersion;
        @Column(name="ma_lenh_ky",columnDefinition="uniqueidentifier") UUID key;
        @JdbcTypeCode(SqlTypes.BINARY) @Column(name="bam_lenh_ky",length=32,columnDefinition="binary(32)") byte[] intent;
        @Column(name="operation_id",columnDefinition="uniqueidentifier") UUID operation;
        @Nationalized @Column(name="vung_ky_json",length=1000) String geometry;
        @Column(name="tep_dau_vao_id") Long input;
        @Column(name="bam_dau_vao",length=64) String inputHash;
        @Column(name="chung_thu_id",columnDefinition="uniqueidentifier") UUID certificate;
        @Column(name="ca_user_id",columnDefinition="uniqueidentifier") UUID caUser;
        @Nationalized @Column(name="serial_ca",length=1000) String serial;
        @Nationalized @Column(name="ten_ca",length=512) String name;
        @Column(name="document_ca_id",columnDefinition="uniqueidentifier") UUID document;
        @Column(name="receipt_ca_id",columnDefinition="uniqueidentifier") UUID receiptId;
        @Nationalized @Column(name="bien_nhan_json",columnDefinition="nvarchar(max)") String receipt;
        @Column(name="tep_dau_ra_id") Long output;
        @Column(name="bam_dau_ra",length=64) String outputHash;
        @Column(name="ky_luc",columnDefinition="datetimeoffset(7)") OffsetDateTime signedAt;
        @Column(name="ma_loi",length=100) String error;
        @Column(name="lease_id",columnDefinition="uniqueidentifier") UUID lease;
        @Column(name="lease_den",columnDefinition="datetimeoffset(7)") OffsetDateTime leaseUntil;
        @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime created;
        @Column(name="cap_nhat_luc",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime updated;
        public Step() {}
    }
}
