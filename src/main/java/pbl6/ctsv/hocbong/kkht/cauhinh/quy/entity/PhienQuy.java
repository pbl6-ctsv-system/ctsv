package pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.TinhTienQuy;

@Entity @Table(name="kkht_phien_quy",schema="dbo") @Immutable
public class PhienQuy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="nhom_quy_id",nullable=false) private Long nhomQuyId;
    @Column(name="phien_ban",nullable=false) private int phienBan;
    @Column(name="phien_truoc_id") private Long phienTruocId;
    @Column(name="so_sinh_vien",nullable=false) private int soSinhVien;
    @Column(name="tong_hoc_phi",nullable=false,precision=35,scale=10) private BigDecimal tongHocPhi;
    @Column(name="so_du_ky_truoc",nullable=false,precision=37,scale=12) private BigDecimal soDuKyTruoc;
    @Column(name="quy_phat_sinh",nullable=false,precision=37,scale=12) private BigDecimal quyPhatSinh;
    @Column(name="quy_su_dung",nullable=false,precision=38,scale=12) private BigDecimal quySuDung;
    @Column(name="phien_nguon",nullable=false,length=43) private String phienNguon;
    @Nationalized @Column(name="can_cu_json",nullable=false,columnDefinition="nvarchar(max)") private String canCuJson;
    @Column(name="nguoi_tao_id",nullable=false) private Long nguoiTaoId;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="tao_luc",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime taoLuc;
    @JdbcTypeCode(SqlTypes.UUID) @Column(name="correlation_id",nullable=false,columnDefinition="uniqueidentifier") private UUID correlationId;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_goc",nullable=false,length=8,columnDefinition="binary(8)") private byte[] phienBanGoc;
    protected PhienQuy() {}
    public PhienQuy(NhomQuy root,PhienQuy previous,int count,TinhTienQuy.KetQua money,String source,String basis,long actor,OffsetDateTime now,UUID correlation){
        nhomQuyId=root.getId();phienBan=previous==null?1:Math.addExact(previous.phienBan,1);phienTruocId=previous==null?null:previous.id;
        soSinhVien=count;tongHocPhi=money.total();soDuKyTruoc=money.opening();quyPhatSinh=money.generated();quySuDung=money.budget();
        phienNguon=source;canCuJson=basis;nguoiTaoId=actor;taoLuc=now;correlationId=correlation;phienBanGoc=root.getPhienBan();
    }
    public Long getId(){return id;} public Long getNhomQuyId(){return nhomQuyId;} public int getPhienBan(){return phienBan;}
    public Long getPhienTruocId(){return phienTruocId;} public int getSoSinhVien(){return soSinhVien;}
    public BigDecimal getTongHocPhi(){return tongHocPhi;} public BigDecimal getSoDuKyTruoc(){return soDuKyTruoc;}
    public BigDecimal getQuyPhatSinh(){return quyPhatSinh;} public BigDecimal getQuySuDung(){return quySuDung;}
    public String getPhienNguon(){return phienNguon;} public String getCanCuJson(){return canCuJson;}
    public Long getNguoiTaoId(){return nguoiTaoId;} public OffsetDateTime getTaoLuc(){return taoLuc;}
}
