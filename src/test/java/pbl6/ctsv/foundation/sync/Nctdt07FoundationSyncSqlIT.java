package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import pbl6.ctsv.hocbong.kkht.dotxet.Nctdt07TestDatabase;
import static org.assertj.core.api.Assertions.*;

/** Dedicated, guarded test databases only. Fixture writes roll back on either target. */
class Nctdt07FoundationSyncSqlIT {
 final ObjectMapper json=new ObjectMapper();
 long insert(JdbcTemplate jdbc,String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
 private static javax.sql.DataSource sourceDatabase() throws Exception {
  return Boolean.getBoolean("sync.test.enabled")
    ? SyncTargetTestDatabase.dataSource()
    : Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);
 }
 @Test void programmeSyncUsesDirectNationalMajorAfterPhysicalDropAndRejectsDeprecatedParent()throws Exception{
  var ds=sourceDatabase();
  try(var c=ds.getConnection()){c.setAutoCommit(false);try{
   var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));long source=insert(jdbc,"INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)","SYN-NCTDT07-SYNC-"+UUID.randomUUID());
   long national=insert(jdbc,"INSERT dbo.nganh_quoc_gia(ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) OUTPUT INSERTED.id VALUES(?,?,N'9001')","SYN-NCTDT07-"+UUID.randomUUID(),source);
   UUID epoch=UUID.randomUUID(),owner=UUID.randomUUID();
   for(String resource:List.of("national-majors","programs"))jdbc.update("INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,source_epoch,ct_version,dang_ghi_do) VALUES(?,?,1,?,?,10,0)",source,resource,owner,epoch);
   jdbc.update("INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,source_epoch,che_do,den_version,as_of,trang_thai) VALUES(?,?,N'programs',1,?,?,?,N'full',10,SYSUTCDATETIME(),N'RUNNING')",UUID.randomUUID(),source,owner,UUID.randomUUID(),epoch);
   var data=json.createObjectNode();for(var f:FoundationResourceCatalog.resource("programs").fields())if(!f.json().equals("source_id"))data.putNull(f.json());
   data.put("code","SYN-DIRECT").put("name","CTĐT liên kết trực tiếp").put("national_major_source_id","9001").put("internal_major_source_id","999999");
   var item=json.createObjectNode().put("source_id","9002").put("operation","upsert").putNull("change_version");item.set("data",data);
   var page=json.createObjectNode().put("mode","full").put("source_epoch",epoch.toString()).put("export_id",UUID.randomUUID().toString()).put("to_version","10").put("as_of","2026-12-12T00:00:00Z").putNull("from_version").putNull("next_cursor");page.set("items",json.createArrayNode().add(item));
   var schema=new CtSchema("programs");
   assertThatThrownBy(()->schema.validate(page)).isInstanceOf(IllegalArgumentException.class)
     .hasMessageContaining("CT response schema mismatch");
   data.remove("internal_major_source_id");
   schema.validate(page);
   long local=new JdbcFoundationTarget("programs").apply(c,source,item);assertThat(local).isNotEqualTo(9002L);
   assertThat(jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",Long.class,local)).isEqualTo(national);
   assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.chuong_trinh_dao_tao WHERE id=?",String.class,local)).isEqualTo("ct26-programs-national-major-1");
   assertThat(jdbc.queryForObject("SELECT OBJECT_ID(N'dbo.nganh_noi_bo',N'U')",Integer.class)).isNull();
   assertThat(new JdbcFoundationTarget("programs").apply(c,source,item)).isEqualTo(local);
  }finally{c.rollback();}}
 }
 @Test void retiredFailureIsReadableButCannotAdvertiseOrCreateRetryAndMixedHistoryIsUnchanged()throws Exception{
  var ds=sourceDatabase();
  try(var c=ds.getConnection()){c.setAutoCommit(false);try{
   var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));long source=insert(jdbc,"INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)","SYN-NCTDT07-HISTORY-"+UUID.randomUUID());
   var store=new SyncGroupStore();
   for(boolean retiredFailed:List.of(true,false)){
    UUID group=UUID.randomUUID();String request="[\"internal-majors\",\"programs\"]";
    jdbc.update("INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,chu_so_huu,tong_so_muc,so_muc_thanh_cong,so_muc_that_bai,thoi_diem_ket_thuc) VALUES(?,?,N'CUSTOM',?,N'PARTIAL',?,2,1,1,SYSUTCDATETIME())",group,source,request,UUID.randomUUID());
    jdbc.update("INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai,thoi_diem_ket_thuc) VALUES(?,N'internal-majors',8,?,SYSUTCDATETIME()),(?,N'programs',11,?,SYSUTCDATETIME())",group,retiredFailed?"FAILED":"SUCCESS",group,retiredFailed?"SUCCESS":"FAILED");
    var detail=store.readGroupDetail(c,group);assertThat(detail.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource).containsExactly("internal-majors","programs");assertThat(detail.items().getFirst().order()).isEqualTo(8);
    assertThat(detail.retryable()).isEqualTo(!retiredFailed);
    if(retiredFailed)assertThatThrownBy(()->store.lockAndLoadRetryContext(c,source,group)).isInstanceOfSatisfying(SyncErrors.SyncException.class,e->assertThat(e.errorCode()).isEqualTo("SYNC_GROUP_NOT_RETRYABLE"));
    else assertThat(store.lockAndLoadRetryContext(c,source,group).retryableItems()).containsExactly("programs");
    assertThat(jdbc.queryForObject("SELECT tai_nguyen_yeu_cau_json FROM dbo.dong_bo_goi WHERE id=?",String.class,group)).isEqualTo(request);
   }
  }finally{c.rollback();}}
 }
}
