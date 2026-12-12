package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.*;
import static org.assertj.core.api.Assertions.*;

/** NCTDT-T25/27/34/35/36. Current identity/JSON/constraint/append-only and actual JPA roundtrip.
 * Replaces the obsolete dbo scope1–3 fixtures; isolated historical DDL assertions remain separately. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Nctdt07ScopeSchemaSqlIT {
 final NhomPhamViSqlIT groups=new NhomPhamViSqlIT();
 @BeforeAll void setup()throws Exception{groups.setup();}
 @AfterAll void close(){groups.close();}
 JdbcTemplate jdbc(){return groups.db.jdbc;}
 @Test void currentIdentityForeignKeysAreTrustedAndOldDiscriminatorsAreAbsent(){
  for(String table:List.of("kkht_pham_vi_dot","kkht_nhom_pham_vi"))assertThat(jdbc().queryForObject("SELECT COL_LENGTH(?,N'dinh_dang_pham_vi')",Integer.class,"dbo."+table)).isNull();
  for(String name:List.of("fk_kkht_nhom_pham_vi_scope","fk_kkht_nhom_pham_vi_cohort","fk_kkht_nhom_pham_vi_national_major"))
   assertThat(jdbc().queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE name=? AND is_disabled=0 AND is_not_trusted=0 AND delete_referential_action=0",Integer.class,name)).as(name).isOne();
  assertThat(jdbc().queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.kkht_nhom_pham_vi') AND referenced_object_id=OBJECT_ID(N'dbo.hb_nhom_ctdt') AND is_disabled=0 AND is_not_trusted=0 AND delete_referential_action=0",Integer.class)).isOne();
  assertThat(jdbc().queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.kkht_nhom_pham_vi') AND name=N'uq_hb_configured_scope_group' AND is_unique=1",Integer.class)).isOne();
 }
 long header(long root,long actor){return groups.db.insert("""
  DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,phien_thanh_vien_nguon,tao_boi,tao_luc)
  OUTPUT INSERTED.id INTO @ids VALUES(?,99,N'groups',REPLICATE('A',43),REPLICATE('B',43),?,SYSUTCDATETIME());SELECT id FROM @ids
  """,root,actor);}
 Map<String,Object> member(long scope){return new LinkedHashMap<>(jdbc().queryForMap("SELECT pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,ma_khoa_snapshot,don_vi_id,ma_don_vi_snapshot,ten_don_vi_snapshot,ma_nganh_quoc_gia_snapshot,ten_nganh_quoc_gia_snapshot,nam_tuyen_sinh_snapshot,ctdt_json,nhom_ctdt_id,phien_thanh_vien,ten_nhom_snapshot FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",scope));}
 void insert(Map<String,Object> row){String columns=String.join(",",row.keySet());jdbc().update("INSERT dbo.kkht_nhom_pham_vi("+columns+") VALUES("+String.join(",",Collections.nCopies(row.size(),"?"))+")",row.values().toArray());}
 void rejected(String expected,Runnable work){assertThatThrownBy(work::run).isInstanceOf(org.springframework.dao.DataAccessException.class).satisfies(e->assertThat(NestedExceptionUtils.getMostSpecificCause(e).getMessage()).contains(expected));}
 @Test void actualGroupIdentityRejectsDuplicateWithinOneScope(){groups.db.fixture(f->{
  var g=groups.group(f);var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();
  var row=member(Long.parseLong(groups.body(made).scope().id()));rejected("uq_hb_configured_scope_group",()->insert(row));
 });}
 @ParameterizedTest @ValueSource(strings={"scope-fk","cohort-null","cohort-fk","major-null","major-fk","faculty-null","faculty-fk","group-null","group-fk","member-null","member-zero","year-null","year-invalid","name-empty","member-stale","major-mismatch","name-mismatch"})
 void rejectsMissingMixedOrBrokenConfiguredIdentity(String fault){groups.db.fixture(f->{
  var g=groups.group(f);var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();long scope=Long.parseLong(groups.body(made).scope().id());
  var row=member(scope);row.put("pham_vi_id",header(Long.parseLong(made.body().id()),f.actor().userId()));
  String expected=switch(fault){
   case "scope-fk"->{row.put("pham_vi_id",-1L);yield "fk_kkht_nhom_pham_vi_scope";}
   case "cohort-fk"->{row.put("khoa_hoc_id",-1L);yield "fk_kkht_nhom_pham_vi_cohort";}
   case "major-fk"->{row.put("nganh_quoc_gia_id",-1L);yield "fk_kkht_nhom_pham_vi_national_major";}
   case "faculty-fk"->{row.put("don_vi_id",-1L);yield "FOREIGN KEY";}
   case "group-fk"->{row.put("nhom_ctdt_id",-1L);yield "FOREIGN KEY";}
   case "cohort-null"->{row.put("khoa_hoc_id",null);yield "ck_hb_configured_scope_member";}
   case "major-null"->{row.put("nganh_quoc_gia_id",null);yield "ck_hb_configured_scope_member";}
   case "faculty-null"->{row.put("don_vi_id",null);yield "ck_hb_configured_scope_member";}
   case "group-null"->{row.put("nhom_ctdt_id",null);yield "NULL";}
   case "member-null"->{row.put("phien_thanh_vien",null);yield "NULL";}
   case "member-zero"->{row.put("phien_thanh_vien",0);yield "ck_hb_configured_scope_member";}
   case "year-null"->{row.put("nam_tuyen_sinh_snapshot",null);yield "ck_hb_configured_scope_member";}
   case "year-invalid"->{row.put("nam_tuyen_sinh_snapshot",999);yield "ck_hb_configured_scope_member";}
   case "name-empty"->{row.put("ten_nhom_snapshot","");yield "ck_hb_configured_scope_member";}
   case "member-stale"->{row.put("phien_thanh_vien",2);yield "GROUP_MEMBERSHIP_CHANGED";}
   case "name-mismatch"->{row.put("ten_nhom_snapshot","Khác tên nguồn");yield "GROUP_MEMBERSHIP_CHANGED";}
   case "major-mismatch"->{row.put("nganh_quoc_gia_id",groups.db.insert("INSERT dbo.nganh_quoc_gia(ma) OUTPUT INSERTED.id VALUES(?)","SYN-MISMATCH-"+UUID.randomUUID()));yield "GROUP_MEMBERSHIP_CHANGED";}
   default->throw new AssertionError(fault);
  };
  rejected(expected,()->insert(row));
 });}
 @ParameterizedTest @ValueSource(strings={"missing","empty","unknown-field","numeric-id","noncanonical-id","duplicate-programme","wrong-member","start-id","start-code","type"})
 void validatesCompleteProgrammeSnapshotAgainstMembershipAndSource(String fault){groups.db.fixture(f->{
  var g=groups.group(f);var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();var row=member(Long.parseLong(groups.body(made).scope().id()));
  row.put("pham_vi_id",header(Long.parseLong(made.body().id()),f.actor().userId()));
  try{
   var json=(com.fasterxml.jackson.databind.node.ArrayNode)groups.db.json.readTree((String)row.get("ctdt_json"));var p=(com.fasterxml.jackson.databind.node.ObjectNode)json.get(0);
   switch(fault){case "missing"->row.put("ctdt_json",null);case "empty"->row.put("ctdt_json","[]");case "unknown-field"->p.put("studentId","1");case "numeric-id"->p.put("id",g.a());case "noncanonical-id"->p.put("id","0"+g.a());case "duplicate-programme"->json.add(p.deepCopy());case "wrong-member"->p.put("id",Long.toString(Long.MAX_VALUE));case "start-id"->p.put("startSemesterId",Long.toString(Long.MAX_VALUE));case "start-code"->p.put("startSemesterCode","0010");case "type"->p.put("programType","CN ");default->throw new AssertionError(fault);}
   if(!Set.of("missing","empty").contains(fault))row.put("ctdt_json",json.toString());
  }catch(java.io.IOException e){throw new AssertionError(e);}
  String expected=switch(fault){case "missing"->"ck_hb_configured_scope_member";case "wrong-member"->"GROUP_MEMBERSHIP_CHANGED";case "start-id","start-code","type"->"GROUP_SOURCE_CHANGED";default->"programme";};
  // SQL error numbers distinguish the metadata allowlist from later membership/source guards.
  if(expected.equals("programme"))assertThatThrownBy(()->insert(row)).satisfies(e->{var cause=NestedExceptionUtils.getMostSpecificCause(e);assertThat(cause).isInstanceOf(java.sql.SQLException.class);assertThat(((java.sql.SQLException)cause).getErrorCode()).isEqualTo(51962);});
  else rejected(expected,()->insert(row));
 });}
 @ParameterizedTest @ValueSource(strings={"scope-update","scope-delete","group-update","group-delete"})
 void keepsAppendOnlyForCurrentSnapshotsIncludingUnreferencedParent(String fault){groups.db.fixture(f->{
  var g=groups.group(f);var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();boolean parent=fault.startsWith("scope");
  long id=parent?header(Long.parseLong(made.body().id()),f.actor().userId()):jdbc().queryForObject("SELECT id FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",Long.class,Long.parseLong(groups.body(made).scope().id()));
  String table=parent?"kkht_pham_vi_dot":"kkht_nhom_pham_vi";
  String sql=fault.endsWith("delete")?"DELETE dbo."+table+" WHERE id=?":"UPDATE dbo."+table+" SET "+(parent?"phien_nguon=REPLICATE('C',43)":"ten_nhom_snapshot=N'Tên hợp lệ khác'")+" WHERE id=?";
  assertThatThrownBy(()->jdbc().update(sql,id)).satisfies(e->{var cause=NestedExceptionUtils.getMostSpecificCause(e);assertThat(cause).isInstanceOf(java.sql.SQLException.class);assertThat(((java.sql.SQLException)cause).getErrorCode()).isEqualTo(parent?51920:51921);});
 });}
 @Test void realEntityFlushClearReadbackKeepsSelectedRevisionAndExactUnicodeSnapshot(){groups.db.fixture(f->{
  var g=groups.group(f);jdbc().update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'Chương trình Kỹ sư — tiếng Việt' WHERE id=?",g.a());
  var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();long id=Long.parseLong(groups.body(made).scope().id());
  var before=member(id);groups.db.em.flush();groups.db.em.clear();
  var scope=groups.db.em.find(PhienPhamViDotXet.class,id);assertThat(scope.getMembershipRevision()).isEqualTo(groups.body(made).scope().membershipRevision());
  var saved=groups.db.em.createQuery("from NhomPhamVi where phamViId=:id",NhomPhamVi.class).setParameter("id",id).getSingleResult();
  assertThat(saved.getGroupId()).isEqualTo(g.groupId());assertThat(saved.getMembershipRevision()).isEqualTo(1);assertThat(saved.getGroupName()).isEqualTo("SYN Nhom");
  assertThat(saved.getProgrammesJson()).isEqualTo(before.get("ctdt_json"));
  try{assertThat(groups.db.json.readTree(saved.getProgrammesJson())).isEqualTo(groups.db.json.valueToTree(groups.body(made).scope().groups().getFirst().programmes()));}catch(java.io.IOException e){throw new AssertionError(e);}
  assertThat(saved.getProgrammesJson()).contains("Chương trình Kỹ sư — tiếng Việt");
 });}
 @Test void failedUnitOfWorkRollsBackNewScopeAndGroupTogether(){
  long scopes=jdbc().queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot",Long.class),members=jdbc().queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi",Long.class);
  assertThatThrownBy(()->groups.db.tx.executeWithoutResult(s->{var f=groups.db.seed();var g=groups.group(f);var made=groups.writer.tao(groups.command(f,g),f.key(),f.actor()).view();var row=member(Long.parseLong(groups.body(made).scope().id()));row.put("pham_vi_id",header(Long.parseLong(made.body().id()),f.actor().userId()));row.put("khoa_hoc_id",-1L);insert(row);})).hasStackTraceContaining("fk_kkht_nhom_pham_vi_cohort");
  assertThat(jdbc().queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot",Long.class)).isEqualTo(scopes);assertThat(jdbc().queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi",Long.class)).isEqualTo(members);
 }
}
