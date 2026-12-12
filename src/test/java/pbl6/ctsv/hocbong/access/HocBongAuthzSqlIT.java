package pbl6.ctsv.hocbong.access;

import java.time.Clock;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.authz.*;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;

/** Real SQL catalogue/resolver. Every synthetic user/grant/deny mutation rolls back. No Auth/storage network. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HocBongAuthzSqlIT {
 DataSource source;
 @BeforeAll void upgradePreservingExistingData()throws Exception{
  source=ScholarshipTestDatabase.source();var before=new JdbcTemplate(source);
  var history=before.queryForList("SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank");
  long grants=before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung",Long.class);
  long rounds=before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class);
  long audit=before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
  source=ScholarshipTestDatabase.migrate();
  assertThat(before.queryForList("SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<=? ORDER BY installed_rank",history.size())).usingRecursiveComparison().isEqualTo(history);
  assertThat(before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung",Long.class)).isEqualTo(grants);
  assertThat(before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class)).isEqualTo(rounds);
  assertThat(before.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);
 }
 @Test void catalogueActivatesOnlyImplementedRightsAndDoesNotGrantLeadershipCouncilRights(){
  var j=new JdbcTemplate(source);assertThat(j.queryForList("SELECT ma FROM dbo.quyen WHERE ma LIKE N'hocbong.%' ORDER BY ma",String.class)).containsExactly(QuyenHocBong.CONFIG,QuyenHocBong.MANAGE,QuyenHocBong.READ);
  assertThat(j.queryForObject("SELECT chi_doc FROM dbo.quyen WHERE ma=?",Boolean.class,QuyenHocBong.READ)).isTrue();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id WHERE c.ma_phan_he_ap_dung=N'HOC_BONG' AND r.ma=N'cv_ctsv'",Integer.class)).isEqualTo(4);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id WHERE c.ma_phan_he_ap_dung=N'HOC_BONG' AND r.ma IN(N'pho_truong_phong',N'pho_hieu_truong',N'admin_ctsv')",Integer.class)).isZero();
 }
 @Test void canonicalGrantHasExactPermissionsAndDenyDoesNotCreateWildcardOrReadInheritance()throws Exception{fixture(j->{
  long user=user(j),grant=grant(j,user,"cv_ctsv","HOC_BONG",-60,null);var authz=authz(j);
  assertThat(authz.resolveManagementPermissions(user,SubsystemCode.HOC_BONG).permissions()).containsExactlyInAnyOrder(QuyenHocBong.READ,QuyenHocBong.CONFIG,QuyenHocBong.MANAGE,QuyenHocBong.UPLOAD);
  deny(j,grant,user,QuyenHocBong.READ);assertThat(authz.checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.READ).reason()).isEqualTo(DenialReason.PERMISSION_REVOKED_OR_CHANGED);
  assertThat(authz.checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.MANAGE).allowed()).isTrue();
  deny(j,grant,user,QuyenHocBong.MANAGE);assertThat(authz.checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.CONFIG).allowed()).isTrue();
  assertThat(authz.checkManagement(user,SubsystemCode.HOC_BONG,"hocbong.taitro.round.read").allowed()).isFalse();
 });}
 @Test void legacyOtherModuleAdminFutureAndExpiredGrantsNeverOpenHb()throws Exception{fixture(j->{
  long legacy=user(j);j.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,hieu_luc_tu,nguoi_cap_quyen_id) SELECT ?,id,N'HOC_BONG',DATEADD(second,-60,SYSDATETIMEOFFSET()),? FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",legacy,legacy);
  long other=user(j);grant(j,other,"cv_ctsv","DRL",-60,null);
  long admin=user(j);grant(j,admin,"admin_ctsv","CTSV",-60,null);
  long future=user(j);grant(j,future,"cv_ctsv","HOC_BONG",3600,null);
  long expired=user(j);grant(j,expired,"cv_ctsv","HOC_BONG",-120,-10);
  var a=authz(j);for(long id:new long[]{legacy,other,admin,future,expired})assertThat(a.resolveManagementPermissions(id,SubsystemCode.HOC_BONG).isEmpty()).as("No implicit HB permission for %s",id).isTrue();
 });}
 @Test void liveRevocationAndKillSwitchFailClosed()throws Exception{fixture(j->{
  long user=user(j),g=grant(j,user,"cv_ctsv","HOC_BONG",-60,null);var a=authz(j);assertThat(a.checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.MANAGE).allowed()).isTrue();
  j.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den=DATEADD(second,-1,SYSDATETIMEOFFSET()) WHERE id=?",g);
  assertThat(a.checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.MANAGE).allowed()).isFalse();
  j.update("UPDATE dbo.quyen SET dang_hoat_dong=0 WHERE ma=?",QuyenHocBong.READ);
  assertThat(authz(j).checkManagement(user,SubsystemCode.HOC_BONG,QuyenHocBong.READ).reason()).isEqualTo(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
 });}
 static FoundationAuthzService authz(JdbcTemplate j){return new FoundationAuthzService(new PermissionCatalogCache(j,Clock.systemUTC()),new AuthzGrantReader(j),new PermissionResolver());}
 void fixture(java.util.function.Consumer<JdbcTemplate> action)throws Exception{try(var c=source.getConnection()){c.setAutoCommit(false);try{action.accept(new JdbcTemplate(new SingleConnectionDataSource(c,true)));}finally{c.rollback();}}}
 static long user(JdbcTemplate j){String key=UUID.randomUUID().toString().substring(0,8);long id=j.queryForObject("INSERT dbo.nguoi_dung(ho_ten,dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(N'SYN-HBAZ fixture',?,1)",Long.class,"SYN-HBAZ-"+key+"@example.invalid");j.update("INSERT dbo.can_bo(ma_cb,ho_ten,nguoi_dung_id) VALUES(?,N'SYN-HBAZ fixture',?)","HB"+key,id);return id;}
 static long grant(JdbcTemplate j,long user,String role,String module,int from,Integer end){return j.queryForObject("SET NOCOUNT ON; DECLARE @created TABLE(id bigint); INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id,thoi_diem_tao,la_grant_chuan) OUTPUT INSERTED.id INTO @created SELECT ?,id,?,NULL,0,DATEADD(second,?,SYSDATETIMEOFFSET()),CASE WHEN ? IS NULL THEN NULL ELSE DATEADD(second,CAST(? AS int),SYSDATETIMEOFFSET()) END,?,SYSDATETIMEOFFSET(),1 FROM dbo.vai_tro WHERE ma=?; SELECT id FROM @created",Long.class,user,module,from,end,end,user,role);}
 static void deny(JdbcTemplate j,long grant,long actor,String permission){j.update("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id,quyen_id,nguoi_tao_id) SELECT ?,id,? FROM dbo.quyen WHERE ma=?",grant,actor,permission);}
}
