package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity;
import jakarta.persistence.*;
@Entity @Table(name="hb_nhom_ctdt_thanh_vien",schema="dbo")
public class ThanhVienNhomCtdt {
 @Id @Column(name="chuong_trinh_dao_tao_id",nullable=false) private long chuongTrinhId;
 @Column(name="nhom_ctdt_id",nullable=false) private long nhomId;
 protected ThanhVienNhomCtdt(){}
 public ThanhVienNhomCtdt(long group,long programme){nhomId=group;chuongTrinhId=programme;}
 public long getChuongTrinhId(){return chuongTrinhId;}public long getNhomId(){return nhomId;}
}
