package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.config.NhomCtdtConfiguration;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetNhomConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** NCTDT replaces V67 inferred-group/legacy-format cases. Real SQL/JPA/wiring; fixtures rollback. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NhomPhamViSqlIT {
 HocBongSqlFixture db=new HocBongSqlFixture();AnnotationConfigApplicationContext child;
 DotXetNhomService writer;PhamViNhomService scope;NhomCtdtService configured;
 @BeforeAll void setup()throws Exception{
  db.setup();child=new AnnotationConfigApplicationContext();child.setParent(db.context);
  child.getEnvironment().getPropertySources().addFirst(new MapPropertySource("groups",Map.of("ctsv.foundation.enabled","true")));
  child.registerBean(NhomCtdtDanhMucSource.class,()->new NhomCtdtDanhMucRepository(db.jdbc,db.json));
  child.registerBean(AuthAccess.class,()->mock(AuthAccess.class));child.register(NhomCtdtConfiguration.class,DotXetNhomConfiguration.class);child.refresh();
  writer=child.getBean(DotXetNhomService.class);scope=child.getBean(PhamViNhomService.class);configured=child.getBean(NhomCtdtService.class);
 }
 @AfterAll void close(){if(child!=null)child.close();db.close();}
 record Group(long cohort,long groupId,long national,long faculty,long a,long b){}
 Group group(HocBongSqlFixture.Fixture f){
  // Rollback fixtures use 8810; committed race fixtures allocate another unused canonical semester.
  String year="20"+db.jdbc.queryForObject("SELECT LEFT(ma,2) FROM dbo.hoc_ky WHERE id=?",String.class,f.source());
  String m="SYN-NCTDT-SCOPE-"+UUID.randomUUID();long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
  long national=db.jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",Long.class,a);
  long faculty=db.insert("INSERT dbo.don_vi(ma,ten,loai_don_vi) OUTPUT INSERTED.id VALUES(?,N'SYN Khoa','KHOA')",m);
  db.jdbc.update("UPDATE dbo.nganh_quoc_gia SET don_vi_id=? WHERE id=?",faculty,national);
  long cohort=db.insert("INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon) OUTPUT INSERTED.id VALUES(?,?)",m,year);
  db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET bat_dau_nguon=?,khoa_quan_ly_id=? WHERE id=?",(Boolean.getBoolean("hocbong.nctdt08.test.enabled")?year+"-08-21":year),faculty,a);
  long b=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTDT B',?,?,?,?,'KS')",m+"-B",national,faculty,(Boolean.getBoolean("hocbong.nctdt08.test.enabled")?year+"-08-21":year),f.source());
  var made=configured.tao(new NhomCtdtValidator.Tao("SYN Nhom",cohort,faculty,List.of(a,b),f.source(),new BigDecimal("-100.000000000001"),configured.nguon(cohort,faculty,null,null).catalogRevision()),UUID.randomUUID(),f.actor());
  return new Group(cohort,Long.parseLong(made.view().body().id()),national,faculty,a,b);
 }
 Tao command(HocBongSqlFixture.Fixture f,Group g){return new Tao(f.source(),scope.khaDung(f.source(),null).revision(),new Selection(List.of(new Key(g.groupId(),1))),f.rule(),false,"KHONG_LOC");}
 Sua update(Tao c){return new Sua(c.catalogRevision(),c.scope(),c.ruleVersionId(),c.applyGraduationEligibility(),c.programTypeFilter());}
 DotXetNhomDtos.DotXet body(DotXetNhomDtos.View v){return (DotXetNhomDtos.DotXet)v.body();}
 long count(String table){return db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class);}
 @Test void explicitConfiguredGroupUsesDirectFacultyWithoutNationalMajor(){db.fixture(f->{var g=group(f);var c=scope.catalog(f.source(),g.cohort(),g.faculty(),g.a(),null,new int[]{0,20},null);
  assertThat(c.items()).singleElement().satisfies(i->{assertThat(i.selectable()).isTrue();assertThat(i.group().groupId()).isEqualTo(""+g.groupId());assertThat(i.group().nationalMajorId()).isNull();assertThat(i.group().programmes()).extracting(p->p.id()).containsExactly(""+g.a(),""+g.b());});
  assertThat(db.jdbc.queryForObject("SELECT COL_LENGTH(N'dbo.chuong_trinh_dao_tao',N'nganh_noi_bo_id')",Integer.class)).isNull();
 });}
 @Test void createStoresExactSnapshotAndNoStudentCopyThenNoopKeepsInputRevision(){db.fixture(f->{var g=group(f);long students=count("sinh_vien"),facts=count("du_lieu_hoc_vu_dong_bo");var c=command(f,g);var made=writer.tao(c,f.key(),f.actor()).view();var b=body(made);
  assertThat(b.inputRevision()).isEqualTo(1);assertThat(b.scope().membershipRevision()).hasSize(43);assertThat(b.scope().groups().getFirst().membershipChanged()).isFalse();assertThat(count("sinh_vien")).isEqualTo(students);assertThat(count("du_lieu_hoc_vu_dong_bo")).isEqualTo(facts);
  assertThat(db.jdbc.queryForObject("SELECT ctdt_json FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",String.class,Long.parseLong(b.scope().id()))).contains("\"id\":\""+g.a()+"\"","\"id\":\""+g.b()+"\"");
  long audits=count("hb_nhat_ky");assertThat(writer.capNhat(Long.parseLong(b.id()),update(c),made.etag(),f.actor())).isEqualTo(made);assertThat(count("hb_nhat_ky")).isEqualTo(audits);assertThat(writer.tao(c,f.key(),f.actor()).replayed()).isTrue();
 });}
 @Test void membershipEditWarnsUntilExplicitScopeUpdateAndNeverRewritesOldJson(){db.fixture(f->{var g=group(f);var before=writer.tao(command(f,g),f.key(),f.actor()).view();long id=Long.parseLong(before.body().id());String old=body(before).scope().id();String snapshot=db.jdbc.queryForObject("SELECT ctdt_json FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",String.class,Long.parseLong(old));
  var cfg=configured.doc(g.groupId());configured.sua(g.groupId(),new NhomCtdtValidator.Sua(List.of(g.b()),configured.nguon(g.cohort(),g.faculty(),null,g.groupId()).catalogRevision()),cfg.etag(),f.actor());
  var changed=writer.doc(id);assertThat(body(changed).scope().groups().getFirst().membershipChanged()).isTrue();assertThat(body(changed).scope().groups().getFirst().programmes()).extracting(p->p.id()).containsExactly(""+g.b());assertThat(changed.etag()).isNotEqualTo(before.etag());assertThatThrownBy(()->writer.kiemTraNhomTheoNguon(body(changed))).hasMessage("PREPARED_DATA_CHANGED");
  var next=writer.capNhat(id,new Sua(scope.khaDung(f.source(),id).revision(),new Selection(List.of(new Key(g.groupId(),2))),f.rule(),false,"KHONG_LOC"),changed.etag(),f.actor());
  assertThat(body(next).scope().revision()).isEqualTo(2);assertThat(body(next).inputRevision()).isEqualTo(2);assertThat(body(next).scope().groups().getFirst().membershipChanged()).isFalse();assertThat(db.jdbc.queryForObject("SELECT ctdt_json FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",String.class,Long.parseLong(old))).isEqualTo(snapshot);
 });}
 @Test void deletedGroupRemainsNamedAndWarnsInItsRound(){db.fixture(f->{var g=group(f);var before=writer.tao(command(f,g),f.key(),f.actor()).view();var cfg=configured.doc(g.groupId());configured.xoa(g.groupId(),cfg.etag(),f.actor());var current=body(writer.doc(Long.parseLong(before.body().id()))).scope().groups().getFirst();assertThat(current.deleted()).isTrue();assertThat(current.membershipChanged()).isTrue();assertThat(current.groupName()).isEqualTo("SYN Nhom");assertThat(current.programmes()).isEmpty();});}
 @Test void unrecognizedProgrammeTypeRemainsNullInsteadOfBeingTrimmedBySql(){db.fixture(f->{var g=group(f);
  db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET loai_ctdt_nguon=N'CN ' WHERE id=?",g.a());
  var saved=body(writer.tao(command(f,g),f.key(),f.actor()).view());
  assertThat(saved.scope().groups().getFirst().programmes()).filteredOn(p->p.id().equals(""+g.a())).singleElement().satisfies(p->assertThat(p.programType()).isNull());
  assertThat(db.jdbc.queryForObject("SELECT ctdt_json FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?",String.class,Long.parseLong(saved.scope().id()))).contains("\"programType\":null");
 });}
 @Test void twoConfiguredGroupsOfOneCohortAndMajorRemainSeparateWithinOneScope(){db.fixture(f->{var g=group(f);var cfg=configured.doc(g.groupId());
  configured.sua(g.groupId(),new NhomCtdtValidator.Sua(List.of(g.a()),configured.nguon(g.cohort(),g.faculty(),null,g.groupId()).catalogRevision()),cfg.etag(),f.actor());
  var second=configured.tao(new NhomCtdtValidator.Tao("SYN Nhom B",g.cohort(),g.faculty(),List.of(g.b()),f.source(),BigDecimal.ZERO,configured.nguon(g.cohort(),g.faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.actor());
  long other=Long.parseLong(second.view().body().id());var saved=body(writer.tao(new Tao(f.source(),scope.khaDung(f.source(),null).revision(),new Selection(List.of(new Key(g.groupId(),2),new Key(other,1))),f.rule(),false,"KHONG_LOC"),f.key(),f.actor()).view());
  assertThat(saved.scope().groups()).hasSize(2).extracting(v->v.groupId()).containsExactly(""+g.groupId(),""+other);
  assertThat(saved.scope().groups().getFirst().programmes()).extracting(v->v.id()).containsExactly(""+g.a());
  assertThat(saved.scope().groups().getLast().programmes()).extracting(v->v.id()).containsExactly(""+g.b());
 });}
}
