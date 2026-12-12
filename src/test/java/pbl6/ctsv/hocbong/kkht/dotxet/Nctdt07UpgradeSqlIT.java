package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatExcel;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real V92 fixture -> backup/dry-run/rollback -> Flyway93 -> byte-for-byte preservation + replay.
 * Only authorized UPGRADE DB, retained SYN commit; no history/data cleanup. Auth/grant are STUB.
 * V92 scope fixture writes the old required format5 explicitly; post-upgrade uses production repository. */
class Nctdt07UpgradeSqlIT {
 static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules();
 static final Path RECORD=Path.of("target/nctdt07-upgrade-preservation.json");
 static final Set<String> SCOPE_OLD=Set.of("dinh_dang_pham_vi","nganh_noi_bo_id","chuong_trinh_dao_tao_id","ma_nganh_snapshot","ten_nganh_snapshot","ma_ctdt_snapshot","ten_ctdt_snapshot","loai_ctdt_snapshot","hoc_ky_bat_dau_ctdt_id","ma_ky_bat_dau_ctdt_snapshot","so_sv_nguon");
 record Gold(HsiDuLieuSqlIT.Fixture fixture,long runId,long selectionId,long exportId,Map<String,String> hashes,String roundJson,String roundTag,String history92,String backup){}
 String json(Object value){try{return JSON.writeValueAsString(value);}catch(Exception e){throw new AssertionError(e);}}
 static HocBongSqlFixture fixture(boolean before){return new HocBongSqlFixture(){
  @Override DataSource database()throws Exception{return Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,before?"92":null);}
  @Override void configureContext(AnnotationConfigApplicationContext c){if(before)c.registerBean("v92ScopeFixture",PhamViRepository.class,()->new Nctdt07V92ScopeRepository(em,jdbc),definition->definition.setPrimary(true));}
 };}
 HoanTatLanXetSqlIT harness(boolean before)throws Exception{var h=new HoanTatLanXetSqlIT();h.base.fund.hsi.groups.db=fixture(before);h.setup();return h;}
 <T>T tx(HoanTatLanXetSqlIT h,Supplier<T> work){return h.db().tx.execute(s->work.get());}
 void grants(HoanTatLanXetSqlIT h,HsiDuLieuSqlIT.Fixture f){
  when(h.base.auth.requireAcceptedWorkAccess(any(),any())).thenReturn(new AuthAccess.State(h.base.principal.accountId(),true,"1",true));
  when(h.db().identities.identify(any(),eq(false))).thenReturn(new FoundationAccess.Identity(f.base().actor().userId(),null,h.base.principal));
  when(h.db().roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(f.base().actor().roleId())));
 }
 @Test void preservesAllNewOperationsMoneyAndReceiptsWhileDroppingOnlyRetiredSchema()throws Exception{
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var jdbc=new JdbcTemplate(ds);
  int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
  Gold gold;
  if(version==92){
   var h=harness(true);
   try{
    var f=tx(h,()->ownedFixture(h));grants(h,f);
    tx(h,()->{if(h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=? AND diem_nguon<>6",Integer.class,f.a(),f.base().source())>0)h.eligible(f);h.base.fund.save(f,h.base.fund.preview(f));return null;});
    var oldRuns=jdbc.queryForList("SELECT id FROM dbo.kkht_lan_xet WHERE dot_xet_id=? ORDER BY id",Long.class,f.round());assertThat(oldRuns).hasSizeLessThanOrEqualTo(1);
    long run=oldRuns.isEmpty()?tx(h,()->h.enqueue(f)):oldRuns.getFirst();
    if(!"succeeded".equals(jdbc.queryForObject("SELECT trang_thai FROM dbo.kkht_lan_xet WHERE id=?",String.class,run)))h.worker.tinh(h.worker.nhan(run).orElseThrow(()->new AssertionError("Owned SYN run is still active; inspect/recover it before retrying, never create another run")));
    var oldSelections=jdbc.queryForList("SELECT id FROM dbo.kkht_lua_chon_xuat WHERE lan_xet_id=? ORDER BY id",Long.class,run);assertThat(oldSelections).hasSizeLessThanOrEqualTo(1);
    long selected=oldSelections.isEmpty()?tx(h,()->{var result=h.read().danhSach(f.round(),run,new int[]{0,20},null,null,null,null);return Long.parseLong(h.read().luu(f.round(),run,new KetQuaDtos.LuaChon(result.resultHash(),"all",List.of()),UUID.randomUUID(),"\""+result.resultHash()+"\"",f.base().actor()).body().id());}):oldSelections.getFirst();
    var oldExports=jdbc.queryForList("SELECT id FROM dbo.hb_ban_xuat WHERE lan_xet_id=? ORDER BY id",Long.class,run);assertThat(oldExports).hasSizeLessThanOrEqualTo(1);
    long exported=oldExports.isEmpty()?tx(h,()->Long.parseLong(BanXuatSqlIT.service(h).xacNhan(f.round(),run,new BanXuatDtos.XacNhan(UUID.randomUUID(),selected,BanXuatExcel.VERSION),"\""+h.base.repo.doc(run).getResultHash()+"\"",f.base().actor()).body().id())):oldExports.getFirst();
    tx(h,()->{var own=h.db().jdbc.queryForList("SELECT id FROM dbo.kkht_nhom_quy WHERE can_cu_so_du=N'SYN-NCTDT07 owner opening: preserve exact money'",Long.class);assertThat(own).hasSizeLessThanOrEqualTo(1);
     if(own.isEmpty()){long legacy=h.db().insert("INSERT dbo.nganh_noi_bo(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN inactive provenance')","SYN-NCTDT07-"+UUID.randomUUID());
      h.db().jdbc.update("INSERT dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id,so_du_ky_truoc,can_cu_so_du) VALUES(?,?,?,-123.000000000001,N'SYN-NCTDT07 owner opening: preserve exact money')",f.base().source(),f.group().cohort(),legacy);}
     else assertThat(h.db().jdbc.queryForObject("SELECT so_du_ky_truoc FROM dbo.kkht_nhom_quy WHERE id=?",java.math.BigDecimal.class,own.getFirst())).isEqualByComparingTo("-123.000000000001");return null;});
    var round=tx(h,()->h.base.fund.hsi.groups.writer.doc(f.round()));
    gold=new Gold(f,run,selected,exported,fingerprints(jdbc),json(round.body()),round.etag(),history(jdbc),null);
   }finally{h.close();}
   guardDryRuns(ds);dryRunAndRollback(ds);assertThat(fingerprints(jdbc)).isEqualTo(gold.hashes());assertThat(history(jdbc)).isEqualTo(gold.history92());
   String backup=backup(ds);gold=new Gold(gold.fixture(),gold.runId(),gold.selectionId(),gold.exportId(),gold.hashes(),gold.roundJson(),gold.roundTag(),gold.history92(),backup);
   JSON.writeValue(RECORD.toFile(),gold);
   Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,null);
  }else{
   assertThat(version).isEqualTo(93);assertThat(RECORD).as("Never invent a baseline after upgrade").exists();gold=JSON.readValue(RECORD.toFile(),Gold.class);
  }
  assertThat(fingerprints(jdbc)).isEqualTo(gold.hashes());assertThat(history(jdbc)).isEqualTo(gold.history92());
  assertThat(jdbc.queryForObject("SELECT OBJECT_ID(N'dbo.nganh_noi_bo',N'U')",Integer.class)).isNull();assertThat(jdbc.queryForObject("SELECT OBJECT_ID(N'dbo.kkht_hoc_phi_sinh_vien_ky',N'U')",Integer.class)).isNull();
  for(String col:List.of("nganh_noi_bo_id","nganh_noi_bo_id_goc_nguon"))assertThat(jdbc.queryForObject("SELECT COL_LENGTH(N'dbo.chuong_trinh_dao_tao',?)",Integer.class,col)).isNull();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  var h=harness(false);final Gold expected=gold;
  try{grants(h,gold.fixture());tx(h,()->{
   var f=expected.fixture();var view=h.base.fund.hsi.groups.writer.doc(f.round());assertThat(json(view.body())).isEqualTo(expected.roundJson());assertThat(view.etag()).isEqualTo(expected.roundTag());
   long audits=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
   var saved=(pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.DotXet)view.body();
   var command=new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.Tao(f.base().source(),saved.scope().catalogRevision(),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Selection(List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.Key(f.group().groupId(),1))),f.base().rule(),saved.applyGraduationEligibility(),saved.programTypeFilter());
   var replay=h.base.fund.hsi.groups.writer.tao(command,f.base().key(),f.base().actor());assertThat(replay.replayed()).isTrue();assertThat(replay.view()).isEqualTo(view);
   assertThat(h.base.fund.hsi.groups.writer.lookup(f.base().key(),f.base().actor()).dotXetId()).isEqualTo(""+f.round());
   assertThatThrownBy(()->h.base.fund.hsi.groups.writer.lookup(f.base().key(),new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(f.base().actor().userId()+1,null,null))).hasMessage("NOT_FOUND");
   assertThat(h.read().luaChon(f.round(),expected.runId(),expected.selectionId()).selectedCount()).isEqualTo(1);
   var exports=BanXuatSqlIT.service(h);var context=exports.chuanBi(f.round(),expected.runId(),expected.exportId());assertThat(context.selectedIds()).hasSize(1);
   try(var file=new BanXuatExcel().tao(context,ids->exports.trang(f.round(),expected.runId(),context,ids));var out=new java.io.ByteArrayOutputStream()){
    file.saoChep(out);try(var book=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(out.toByteArray()))){assertThat(book.getSheet("Danh sách").getLastRowNum()).isEqualTo(1);assertThat(book.getSheet("Quỹ nhóm")).isNotNull();}
   }catch(java.io.IOException e){throw new AssertionError(e);}
   assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audits);return null;
  });}finally{h.close();}
  System.out.println("NCTDT07_UPGRADE: protected projections="+gold.hashes().size()+", old history92 exact, new round/fund/run/result/selection/export/replay + unmapped opening money preserved. Backup verified.");
 }
 HsiDuLieuSqlIT.Fixture ownedFixture(HoanTatLanXetSqlIT h){
  var jdbc=h.db().jdbc;var stored=jdbc.queryForList("SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt07_upgrade_fixture'",String.class);
  if(!stored.isEmpty())try{return JSON.readValue(stored.getFirst(),HsiDuLieuSqlIT.Fixture.class);}catch(Exception e){throw new AssertionError("Owned fixture metadata invalid; never replace it",e);}
  HsiDuLieuSqlIT.Fixture f;
  var rounds=jdbc.queryForList("SELECT id FROM dbo.kkht_dot_xet",Long.class);
  if(rounds.isEmpty())f=h.base.fund.hsi.seed(h.db().seed());
  else{
   // Recover the one verified SYN fixture retained after an interrupted test, never guess user rows.
   assertThat(rounds).hasSize(1);long round=rounds.getFirst();var root=h.db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class).dotXet(round);
   assertThat(jdbc.queryForObject("SELECT dia_chi_email FROM dbo.nguoi_dung WHERE id=?",String.class,root.getCreatedBy())).startsWith("SYN-HB-T037-").endsWith("@example.invalid");
   assertThat(jdbc.queryForObject("SELECT ma FROM dbo.hoc_ky WHERE id=?",String.class,root.getHocKyFoundationId())).isEqualTo("8810");
   var view=h.base.fund.hsi.groups.writer.doc(round);var group=((pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.DotXet)view.body()).scope().groups().getFirst();assertThat(group.groupName()).isEqualTo("SYN Nhom");assertThat(group.programmes()).hasSize(2);
   long a=Long.parseLong(group.programmes().getFirst().id()),b=Long.parseLong(group.programmes().getLast().id());long studentA=jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.du_lieu_hoc_vu_dong_bo WHERE hoc_ky_id=? AND chuong_trinh_dao_tao_id=?",Long.class,root.getHocKyFoundationId(),a),studentB=jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.du_lieu_hoc_vu_dong_bo WHERE hoc_ky_id=? AND chuong_trinh_dao_tao_id=?",Long.class,root.getHocKyFoundationId(),b);
   long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);var base=new HocBongSqlFixture.Fixture(root.getHocKyFoundationId(),root.getPhienQuyTacId(),new pbl6.ctsv.hocbong.access.HocBongAccess.Actor(root.getCreatedBy(),null,role),root.getMaLenhTao());
   var g=new NhomPhamViSqlIT.Group(Long.parseLong(group.cohortId()),Long.parseLong(group.groupId()),Long.parseLong(group.nationalMajorId()),Long.parseLong(group.facultyId()),a,b);
   long external=jdbc.queryForObject("SELECT DISTINCT he_thong_nguon_id FROM dbo.hoc_phi_sinh_vien_ky WHERE hoc_ky_id=?",Long.class,base.source()),academicB=jdbc.queryForObject("SELECT id FROM dbo.du_lieu_hoc_vu_dong_bo WHERE hoc_ky_id=? AND sinh_vien_id=?",Long.class,base.source(),studentB);
   f=new HsiDuLieuSqlIT.Fixture(base,g,studentA,studentB,external,academicB,round,view.etag());
  }
  jdbc.update("EXEC sys.sp_addextendedproperty @name=N'hoc_bong_nctdt07_upgrade_fixture',@value=?",json(f));return f;
 }
 static Map<String,String> fingerprints(JdbcTemplate jdbc){
  var result=new TreeMap<String,String>();
  var tables=jdbc.queryForList("SELECT t.name FROM sys.tables t WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name NOT IN('nganh_noi_bo','kkht_hoc_phi_sinh_vien_ky','flyway_schema_history') AND EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=t.object_id AND i.is_primary_key=1) ORDER BY t.name",String.class);
  for(String table:tables){
   assertThat(table).matches("[A-Za-z0-9_]+");var columns=new ArrayList<>(jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table));
   columns.removeIf(c->table.equals("chuong_trinh_dao_tao")&&Set.of("nganh_noi_bo_id","nganh_noi_bo_id_goc_nguon").contains(c)||table.equals("kkht_nhom_pham_vi")&&SCOPE_OLD.contains(c)||table.equals("kkht_pham_vi_dot")&&c.equals("dinh_dang_pham_vi")||table.equals("kkht_ket_qua_xet")&&c.equals("nganh_noi_bo_id"));
   var keys=jdbc.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal",String.class,"dbo."+table);
   String cols=columns.stream().map(c->"["+c.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(",")),sort=keys.stream().map(c->"["+c.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(","));
   result.put(table,jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT "+cols+" FROM dbo.["+table+"] ORDER BY "+sort+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2)",String.class));
  }return result;
 }
 static String history(JdbcTemplate jdbc){return jdbc.queryForObject("SELECT (SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=92 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
 static void dryRunAndRollback(DataSource ds)throws Exception{
  try(var c=ds.getConnection()){c.setAutoCommit(false);try{String sql=Files.readString(Path.of("src/main/resources/db/migration/V93__hoc_bong_retire_legacy_scope_and_tuition.sql"));for(String batch:sql.split("(?im)^\\s*GO\\s*$"))if(!batch.isBlank())try(var s=c.createStatement()){s.setQueryTimeout(30);s.execute(batch);}try(var s=c.createStatement();var r=s.executeQuery("SELECT OBJECT_ID(N'dbo.nganh_noi_bo',N'U')")){assertThat(r.next()).isTrue();assertThat(r.getObject(1)).isNull();}}finally{c.rollback();}}
 }
 static void guardDryRuns(DataSource ds)throws Exception{
  String preflight=Files.readString(Path.of("src/main/resources/db/migration/V93__hoc_bong_retire_legacy_scope_and_tuition.sql")).split("(?im)^\\s*GO\\s*$")[0];
  for(String fault:List.of("unreviewed-fk","resource-lease","standalone-run"))try(var c=ds.getConnection();var other=ds.getConnection()){
   c.setAutoCommit(false);try{
    long source;try(var p=c.prepareStatement("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)")){p.setString(1,"SYN-NCTDT07-GUARD-"+UUID.randomUUID());try(var r=p.executeQuery()){r.next();source=r.getLong(1);}}
    if(fault.equals("unreviewed-fk"))try(var s=c.createStatement()){s.execute("CREATE TABLE dbo.SYN_NCTDT07_UNREVIEWED(id bigint PRIMARY KEY,major_id bigint REFERENCES dbo.nganh_noi_bo(id))");}
    if(fault.equals("resource-lease"))try(var p=other.prepareStatement("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=0;SELECT @r")){p.setString(1,"ctsv.foundation.ct26:"+source+":programs");try(var r=p.executeQuery()){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isGreaterThanOrEqualTo(0);}}
    if(fault.equals("standalone-run")){
     UUID owner=UUID.randomUUID();
     try(var p=c.prepareStatement("INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu) VALUES(?,N'programs',1,?)")){p.setLong(1,source);p.setObject(2,owner);p.execute();}
     try(var p=c.prepareStatement("INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,source_epoch,che_do,den_version,as_of,trang_thai) VALUES(?,?,N'programs',1,?,?,?,N'full',1,SYSUTCDATETIME(),N'RUNNING')")){p.setObject(1,UUID.randomUUID());p.setLong(2,source);p.setObject(3,owner);p.setObject(4,UUID.randomUUID());p.setObject(5,UUID.randomUUID());p.execute();}
    }
    try(var s=c.createStatement()){s.setQueryTimeout(10);assertThatThrownBy(()->s.execute(preflight)).isInstanceOf(SQLException.class).satisfies(e->assertThat(((SQLException)e).getErrorCode()).isEqualTo(51993));}
   }finally{c.rollback();}
  }
  System.out.println("NCTDT07_GUARDS: unreviewed FK, standalone lease and running row all reject DDL; fixtures rolled back.");
 }
 static String backup(DataSource ds)throws Exception{
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")){
   assertThat(r.next()).isTrue();String directory=r.getString(1);assertThat(Path.of(directory)).isAbsolute();String file=directory+"\\ctsv_hocbong_nctdt07_upgrade_"+UUID.randomUUID()+".bak";
   r.close();for(String operation:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_upgrade_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM"))try(var p=c.prepareStatement(operation)){p.setQueryTimeout(120);p.setString(1,file);p.execute();}return file;
  }
 }
}
