package pbl6.ctsv.mghp.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@EnabledIfSystemProperty(named="backpay.test.enabled",matches="true")
class BackpaySchemaIT {
 long id(org.springframework.jdbc.core.JdbcTemplate jdbc,String sql,Object...args){return jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args);}
 @Test void migrateAndValidateOwnerApprovedClone()throws Exception{
  var jdbc=new JdbcTemplate(BackpayDatabase.migrate());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE name IN(N'mghp_truy_linh_xac_nhan',N'mghp_truy_linh_ky',N'mghp_truy_linh_lan_xuat')",Integer.class)).isEqualTo(3);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.mghp_truy_linh_xac_nhan') AND name=N'phien_ban_ky_thuat' AND system_type_id=189",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.mghp_truy_linh_ky') AND name=N'uq_mghp_tl_student_period' AND is_unique=1",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE name=N'tr_mghp_tl_export_immutable' AND is_disabled=0",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so",Integer.class)).isEqualTo(15);
 }
 @Test void crossRoundDuplicatePeriodAndExportMutationAreRejectedAndRolledBack()throws Exception{
  var ds=BackpayDatabase.migrate();var jdbc=new JdbcTemplate(ds);long before=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_truy_linh_ky",Long.class);
  new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds)).execute(status->{try{
   long student=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.sinh_vien ORDER BY id",Long.class),round=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.mghp_dot_xet ORDER BY id",Long.class),actor=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.nguoi_dung ORDER BY id",Long.class),system=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.he_thong_ngoai ORDER BY id",Long.class);
   String marker="BPS-"+java.util.UUID.randomUUID();long period=id(jdbc,"INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc) VALUES(?,N'BACKPAY schema fixture','20230901','20240131')",marker);
   long other=id(jdbc,"INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'BACKPAY schema fixture',?,N'draft')",marker,period);
   long fee=id(jdbc,"INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,trang_thai_chuan_hoa) VALUES(?,?,1,N'2310',?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),?,N'backpay-test',N'normalized')",student,period,marker,system,marker,"a".repeat(64));
   long one=id(jdbc,"INSERT dbo.mghp_truy_linh_xac_nhan(dot_xet_id,sinh_vien_id,lan_sua_doi,nguon_hash,lua_chon_hash,nguon_json,nguoi_xac_nhan_id,thoi_diem_xac_nhan) VALUES(?,?,1,?,?,N'{}',?,SYSDATETIMEOFFSET())",round,student,"a".repeat(64),"b".repeat(64),actor);
   long two=id(jdbc,"INSERT dbo.mghp_truy_linh_xac_nhan(dot_xet_id,sinh_vien_id,lan_sua_doi,nguon_hash,lua_chon_hash,nguon_json,nguoi_xac_nhan_id,thoi_diem_xac_nhan) VALUES(?,?,1,?,?,N'{}',?,SYSDATETIMEOFFSET())",other,student,"a".repeat(64),"b".repeat(64),actor);
   String insert="INSERT dbo.mghp_truy_linh_ky(xac_nhan_id,sinh_vien_id,hoc_ky_id,hoc_phi_nguon_id,hoc_phi_da_nop,ty_le_mghp,nguon_hash,du_lieu_json) VALUES(?,?,?,?,1,0,?,N'{}')";
   jdbc.update(insert,one,student,period,fee,"a".repeat(64));assertThatThrownBy(()->jdbc.update(insert,two,student,period,fee,"a".repeat(64))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
   long export=id(jdbc,"INSERT dbo.mghp_truy_linh_lan_xuat(ma_lan_xuat,ma_thao_tac,dot_xet_id,nguoi_xuat_id,thoi_diem_xuat,yeu_cau_hash,du_lieu_hash,du_lieu_json) VALUES(?,?,?,?,SYSDATETIMEOFFSET(),?,?,N'{}')",marker,java.util.UUID.randomUUID(),round,actor,"a".repeat(64),"b".repeat(64));
   assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_truy_linh_lan_xuat SET du_lieu_json=N'{\"changed\":true}' WHERE id=?",export)).isInstanceOf(org.springframework.dao.DataAccessException.class);
   return null;
  }finally{status.setRollbackOnly();}});
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_truy_linh_ky",Long.class)).isEqualTo(before);
 }
}
