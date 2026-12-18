package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Current equivalents of canonical writer invariants formerly in FoundationInputHsiSqlIT.
 * Real SQL/JPA, all fixtures rollback. Only the intentional audit fault is mocked. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Nctdt07RoundInvariantSqlIT {
 final NhomPhamViSqlIT h=new NhomPhamViSqlIT();
 @BeforeAll void setup()throws Exception{h.setup();}
 @AfterAll void close(){h.close();}
 @Test void canonicalCreateStoresNoHbAliasStudentCopiesOrPreparedInputs(){h.db.fixture(f->{
  var g=h.group(f);var tables=List.of("hb_hoc_ky","hb_anh_xa_ky_nguon","sinh_vien","du_lieu_hoc_vu_dong_bo","hb_lan_dong_bo","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan");
  var before=new TreeMap<String,Long>();tables.forEach(t->before.put(t,h.count(t)));
  var saved=h.body(h.writer.tao(h.command(f,g),f.key(),f.actor()).view());
  var root=h.db.jdbc.queryForMap("SELECT hoc_ky_id,anh_xa_ky_nguon_id,hoc_ky_foundation_id FROM dbo.kkht_dot_xet WHERE id=?",Long.parseLong(saved.id()));
  assertThat(root.get("hoc_ky_id")).isNull();assertThat(root.get("anh_xa_ky_nguon_id")).isNull();assertThat(root.get("hoc_ky_foundation_id")).isEqualTo(f.source());
  tables.forEach(t->assertThat(h.count(t)).as(t).isEqualTo(before.get(t)));
 });}
 @Test void replayPrecedesChangedCatalogueAndKeyReuseDoesNotWriteAnotherAudit(){h.db.fixture(f->{
  var g=h.group(f);var command=h.command(f,g);var first=h.writer.tao(command,f.key(),f.actor());long audits=h.count("hb_nhat_ky");
  h.db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET bat_dau_nguon='2099' WHERE id=?",g.a());
  assertThat(h.scope.khaDung(f.source(),null).revision()).isNotEqualTo(command.catalogRevision());
  var replay=h.writer.tao(command,f.key(),f.actor());assertThat(replay.replayed()).isTrue();assertThat(replay.view()).isEqualTo(first.view());assertThat(h.count("hb_nhat_ky")).isEqualTo(audits);
  assertThatThrownBy(()->h.writer.tao(new Tao(command.semesterId(),command.catalogRevision(),command.scope(),command.ruleVersionId(),true,command.programTypeFilter()),f.key(),f.actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
  assertThat(h.count("hb_nhat_ky")).isEqualTo(audits);
 });}
 @Test void configurationOnlyCasChangeKeepsScopeWhileNoopAndStaleTagKeepCounters(){h.db.fixture(f->{
  var g=h.group(f);var c=h.command(f,g);var first=h.writer.tao(c,f.key(),f.actor()).view();long id=Long.parseLong(first.body().id()),scopes=h.count("kkht_pham_vi_dot"),audits=h.count("hb_nhat_ky");
  assertThat(h.writer.capNhat(id,h.update(c),first.etag(),f.actor())).isEqualTo(first);assertThat(h.count("hb_nhat_ky")).isEqualTo(audits);
  var changed=h.writer.capNhat(id,new Sua(c.catalogRevision(),c.scope(),c.ruleVersionId(),true,c.programTypeFilter()),first.etag(),f.actor());
  assertThat(changed.etag()).isNotEqualTo(first.etag());assertThat(h.body(changed).inputRevision()).isEqualTo(2);assertThat(h.body(changed).scope()).isEqualTo(h.body(first).scope());
  assertThat(h.count("kkht_pham_vi_dot")).isEqualTo(scopes);assertThat(h.count("hb_nhat_ky")).isEqualTo(audits+1);
  assertThatThrownBy(()->h.writer.capNhat(id,h.update(c),first.etag(),f.actor())).hasMessage("VERSION_CONFLICT");assertThat(h.writer.doc(id)).isEqualTo(changed);
 });}
 @Test void sequenceWithoutCompletedProofRejectsBeforeStaleScope(){h.db.fixture(f->{
  var g=h.group(f);var c=h.command(f,g);h.writer.tao(c,f.key(),f.actor());long roots=h.count("kkht_dot_xet"),audits=h.count("hb_nhat_ky");
  assertThatThrownBy(()->h.writer.tao(new Tao(c.semesterId(),"A".repeat(43),c.scope(),c.ruleVersionId(),false,c.programTypeFilter()),UUID.randomUUID(),f.actor())).hasMessage("ROUND_SEQUENCE_NOT_READY");
  assertThat(h.count("kkht_dot_xet")).isEqualTo(roots);assertThat(h.count("hb_nhat_ky")).isEqualTo(audits);
 });}
 @Test void schemaCannotClearCanonicalSemester(){h.db.fixture(f->{
  var g=h.group(f);long id=Long.parseLong(h.writer.tao(h.command(f,g),f.key(),f.actor()).view().body().id());
  assertThatThrownBy(()->h.db.jdbc.update("UPDATE dbo.kkht_dot_xet SET hoc_ky_foundation_id=NULL WHERE id=?",id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
 });}
 @Test void schemaCannotReassignCanonicalSemesterToAnotherExistingFoundationTerm(){h.db.fixture(f->{
  var g=h.group(f);long id=Long.parseLong(h.writer.tao(h.command(f,g),f.key(),f.actor()).view().body().id());
  long other=h.db.insert("INSERT dbo.hoc_ky(ma,ten) OUTPUT INSERTED.id VALUES(N'8820',N'SYN reassignment target')");
  assertThatThrownBy(()->h.db.jdbc.update("UPDATE dbo.kkht_dot_xet SET hoc_ky_foundation_id=? WHERE id=?",other,id))
   .satisfies(error->{var cause=org.springframework.core.NestedExceptionUtils.getMostSpecificCause(error);assertThat(cause).isInstanceOf(java.sql.SQLException.class);assertThat(((java.sql.SQLException)cause).getErrorCode()).isEqualTo(51961);});
 });}
 @Test void auditFaultRollsBackWholeCanonicalUseCaseIncludingScopeAndRuleUse(){
  var before=new TreeMap<String,Long>();for(String t:List.of("kkht_dot_xet","kkht_pham_vi_dot","kkht_nhom_pham_vi","hb_nhat_ky","hb_nhom_ctdt","kkht_nhom_quy","kkht_phien_ban_quy_tac"))before.put(t,h.count(t));
  var fault=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit failure")).when(fault).ghi(any());
  var broken=new DotXetNhomService(h.db.context.getBean(DotXetRepository.class),h.db.context.getBean(PhamViRepository.class),h.db.context.getBean(KetQuaXetHoanTatAccess.class),h.child.getBean(HocKyHeThongService.class),h.scope,h.db.context.getBean(QuyTacApDungAccess.class),List.of(),fault,h.db.json,Clock.systemUTC());
  assertThatThrownBy(()->h.db.tx.executeWithoutResult(status->{var f=h.db.seed();var g=h.group(f);broken.tao(h.command(f,g),f.key(),f.actor());})).hasMessage("SYN audit failure");
  before.forEach((t,n)->assertThat(h.count(t)).as(t).isEqualTo(n));
 }
 @Test void newFacultyGroupsUseStableGroupIdOrderWithoutInventedNationalMajor(){h.db.fixture(f->{
  var base=h.group(f);long low=h.db.insert("INSERT dbo.nganh_quoc_gia(ma,ten,don_vi_id) OUTPUT INSERTED.id VALUES(?,N'SYN low',?)","SYN-low-"+UUID.randomUUID(),base.faculty());
  long high=h.db.insert("INSERT dbo.nganh_quoc_gia(ma,ten,don_vi_id) OUTPUT INSERTED.id VALUES(?,N'SYN high',?)","SYN-high-"+UUID.randomUUID(),base.faculty());
  long first=group(f,base,high),second=group(f,base,low);assertThat(first).isLessThan(second);
  var selected=new Selection(List.of(new Key(first,1),new Key(second,1)));var command=new Tao(f.source(),h.scope.khaDung(f.source(),null).revision(),selected,f.rule(),false,"KHONG_LOC");
  var view=h.writer.tao(command,f.key(),f.actor()).view();assertThat(h.body(view).scope().groups()).extracting(g->g.groupId()).containsExactly(""+first,""+second);
  h.db.em.flush();h.db.em.clear();assertThat(h.writer.doc(Long.parseLong(view.body().id()))).isEqualTo(view);
 });}
 long group(HocBongSqlFixture.Fixture f,NhomPhamViSqlIT.Group base,long national){
  long programme=h.db.insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN extra',?,?,'2088',?,'CN')","SYN-extra-"+UUID.randomUUID(),national,base.faculty(),f.source());
  var result=h.configured.tao(new NhomCtdtValidator.Tao("SYN extra "+national,base.cohort(),base.faculty(),List.of(programme),f.source(),BigDecimal.ZERO,h.configured.nguon(base.cohort(),base.faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.actor());return Long.parseLong(result.view().body().id());
 }
}
