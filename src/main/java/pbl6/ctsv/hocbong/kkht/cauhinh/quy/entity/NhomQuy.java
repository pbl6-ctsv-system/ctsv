package pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

/** Owner-loaded source balance and shared fund identity. The application only publishes its pointer by SQL CAS. */
@Entity @Table(name="kkht_nhom_quy",schema="dbo")
public class NhomQuy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="khoa_hoc_id",nullable=false) private Long khoaHocId;
    @Column(name="nganh_noi_bo_id") private Long nganhNoiBoId;
    @Column(name="nhom_ctdt_id") private Long nhomCtdtId;
    @Column(name="so_du_ky_truoc",precision=37,scale=12) private BigDecimal soDuKyTruoc;
    @Nationalized @Column(name="can_cu_so_du",columnDefinition="nvarchar(max)") private String canCuSoDu;
    @Column(name="phien_quy_hien_tai_id") private Long phienHienTaiId;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,columnDefinition="rowversion",insertable=false,updatable=false) private byte[] phienBan;
    public Long getId(){return id;}
    public NhomQuy(){}
    public NhomQuy(long term,long cohort,long group,BigDecimal opening,String basis){hocKyId=term;khoaHocId=cohort;nhomCtdtId=group;soDuKyTruoc=opening;canCuSoDu=basis;}
    public Long getNhomCtdtId(){return nhomCtdtId;}
    public Long getHocKyId(){return hocKyId;}
    public Long getKhoaHocId(){return khoaHocId;}
    public Long getNganhNoiBoId(){return nganhNoiBoId;}
    public BigDecimal getSoDuKyTruoc(){return soDuKyTruoc;}
    public String getCanCuSoDu(){return canCuSoDu;}
    public Long getPhienHienTaiId(){return phienHienTaiId;}
    public byte[] getPhienBan(){return phienBan==null?null:phienBan.clone();}
}
