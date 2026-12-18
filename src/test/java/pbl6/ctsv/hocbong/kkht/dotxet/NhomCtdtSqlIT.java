package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;

/** NCTDT01/02 real SQL/JPA/Foundation metadata; no Auth claim. All synthetic writes rollback. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NhomCtdtSqlIT {
 javax.sql.DataSource ds;JdbcTemplate jdbc;jakarta.persistence.EntityManager em;TransactionTemplate tx;LocalContainerEntityManagerFactoryBean factory;
 final ObjectMapper json=new ObjectMapper().findAndRegisterModules();NhomCtdtService service;
 @BeforeAll void setup()throws Exception{
  ds=Boolean.getBoolean("hocbong.nctdt08.test.enabled")?Nctdt08TestDatabase.migrate():Boolean.getBoolean("hocbong.nctdt07.test.enabled")?Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.FRESH,null):HbazRollbackDatabase.migrate();jdbc=new JdbcTemplate(ds);factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
  factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity","pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity","pbl6.ctsv.hocbong.nhatky.entity");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.getJpaPropertyMap().put("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy","individually");factory.afterPropertiesSet();
  var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();tx=new TransactionTemplate(manager);em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
  service=new NhomCtdtService(new NhomCtdtRepository(em,jdbc),new NhomCtdtDanhMucRepository(jdbc,json),new FoundationRepository(em,jdbc),json,new NhatKyHocBongWriter(em,json),Clock.systemUTC());
 }
 @AfterAll void close(){if(factory!=null)factory.destroy();}
 record Fixture(long cohort,long faculty,long major,long a,long b,long term,HocBongAccess.Actor actor){}
 long insert(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
 Fixture seed(){String m="SYN-NCTDT-"+UUID.randomUUID();long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES('9410',?,'2094-09-01')",m);long cohort=insert("INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon) OUTPUT INSERTED.id VALUES(?,'2094')",m);long faculty=insert("INSERT dbo.don_vi(ma,ten,loai_don_vi) OUTPUT INSERTED.id VALUES(?,N'SYN Khoa','KHOA')",m);long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten,don_vi_id) OUTPUT INSERTED.id VALUES(?,N'SYN Ngành',?)",m,faculty);var ids=new ArrayList<Long>();for(String type:List.of("CN","KS"))ids.add(insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT',?,?,'2094-08-21',?,?)",m+type,major,faculty,term,type));long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",m+"@example.invalid");long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'cv_ctsv'",Long.class);return new Fixture(cohort,faculty,major,ids.get(0),ids.get(1),term,new HocBongAccess.Actor(actor,null,role));}
 void fixture(java.util.function.Consumer<Fixture> body){tx.executeWithoutResult(s->{s.setRollbackOnly();body.accept(seed());});}
 NhomCtdtValidator.Tao command(Fixture f,List<Long> ids){return new NhomCtdtValidator.Tao("SYN Nhóm",f.cohort(),f.faculty(),ids,f.term(),new BigDecimal("-10.123456789012"),service.nguon(f.cohort(),f.faculty(),null,null).catalogRevision());}
 @Test void createSubsetWithoutInternalMajorAndReplayPreservesBalanceAndAudit(){fixture(f->{var c=command(f,List.of(f.a()));UUID key=UUID.randomUUID();var made=service.tao(c,key,f.actor());long id=Long.parseLong(made.view().body().id());assertThat(made.view().body().programmes()).extracting(p->p.id()).containsExactly(""+f.a());assertThat(made.view().body().openingBalance().amount()).isEqualTo("-10.123456789012");long audits=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);assertThat(service.tao(c,key,f.actor()).replayed()).isTrue();assertThat(service.lenh(f.actor().userId(),key).groupId()).isEqualTo(""+id);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audits);assertThat(service.danhSach(f.cohort(),f.faculty(),null,null,new int[]{0,20}).totalElements()).isEqualTo(1);});}
 @Test void ownershipIsVisibleAndCannotBeTakenByASecondGroup(){fixture(f->{var first=service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor());var source=service.nguon(f.cohort(),f.faculty(),null,null);assertThat(source.programmes()).filteredOn(p->p.programme().id().equals(""+f.a())).singleElement().satisfies(p->{assertThat(p.selectable()).isFalse();assertThat(p.ownerGroupId()).isEqualTo(first.view().body().id());});assertThatThrownBy(()->service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor())).hasMessage("PROGRAMME_ALREADY_GROUPED");assertThat(service.danhSach(null,null,null,null,new int[]{0,20}).totalElements()).isEqualTo(1);});}
 @Test void memberNoopKeepsTagThenChangeAndDeleteReleaseOwnershipWithoutChangingBalance(){fixture(f->{var made=service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor());long id=Long.parseLong(made.view().body().id());var before=made.view();var unchanged=service.sua(id,new NhomCtdtValidator.Sua(List.of(f.a()),service.nguon(f.cohort(),f.faculty(),null,id).catalogRevision()),before.etag(),f.actor());assertThat(unchanged).isEqualTo(before);var changed=service.sua(id,new NhomCtdtValidator.Sua(List.of(f.b()),service.nguon(f.cohort(),f.faculty(),null,id).catalogRevision()),before.etag(),f.actor());assertThat(changed.body().membershipRevision()).isEqualTo(2);assertThat(changed.body().openingBalance()).isEqualTo(before.body().openingBalance());var deleted=service.xoa(id,changed.etag(),f.actor());assertThat(deleted.body().deleted()).isTrue();assertThat(deleted.body().membershipRevision()).isEqualTo(3);assertThat(service.nguon(f.cohort(),f.faculty(),null,null).programmes()).allMatch(p->p.ownerGroupId()==null);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_quy WHERE nhom_ctdt_id=?",Long.class,id)).isEqualTo(1);});}
 @Test void staleTagCannotModifyTheSavedMembers(){fixture(f->{var made=service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor());long id=Long.parseLong(made.view().body().id());assertThatThrownBy(()->service.sua(id,new NhomCtdtValidator.Sua(List.of(f.b()),service.nguon(f.cohort(),f.faculty(),null,id).catalogRevision()),"\"stale\"",f.actor())).hasMessage("VERSION_CONFLICT");assertThat(service.doc(id).body().programmes()).extracting(p->p.id()).containsExactly(""+f.a());});}

 @Test void missingOrReassignedSourceMemberStaysVisibleAndCanBeRemoved(){fixture(f->{var made=service.tao(command(f,List.of(f.a(),f.b())),UUID.randomUUID(),f.actor());long id=Long.parseLong(made.view().body().id());jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET khoa_quan_ly_id=NULL WHERE id=?",f.a());em.clear();var source=service.nguon(f.cohort(),f.faculty(),null,id);assertThat(source.programmes()).filteredOn(p->p.programme().id().equals(""+f.a())).singleElement().satisfies(p->{assertThat(p.selectable()).isFalse();assertThat(p.ownerGroupId()).isEqualTo(""+id);});var current=service.doc(id);assertThat(current.body().sourceAvailable()).isFalse();var fixed=service.sua(id,new NhomCtdtValidator.Sua(List.of(f.b()),source.catalogRevision()),current.etag(),f.actor());assertThat(fixed.body().sourceAvailable()).isTrue();assertThat(fixed.body().programmes()).extracting(p->p.id()).containsExactly(""+f.b());});}
 @Test void receiptIsActorScopedAndNoOpDoesNotRewriteTheOpeningBalance(){fixture(f->{UUID key=UUID.randomUUID();var made=service.tao(command(f,List.of(f.a())),key,f.actor());assertThatThrownBy(()->service.lenh(f.actor().userId()+1,key)).hasMessage("NOT_FOUND");assertThat(service.lenh(f.actor().userId(),key).groupId()).isEqualTo(made.view().body().id());});}
 @Test void nationalMajorIsOptionalAndDoesNotOwnTheGroupFaculty(){fixture(f->{
  jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=NULL WHERE id=?",f.b());
  var made=service.tao(command(f,List.of(f.a(),f.b())),UUID.randomUUID(),f.actor());
  assertThat(made.view().body().nationalMajorId()).isNull();assertThat(made.view().body().facultyId()).isEqualTo(""+f.faculty());assertThat(made.view().body().sourceAvailable()).isTrue();
  jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=NULL WHERE id=?",f.a());em.clear();
  assertThat(service.doc(Long.parseLong(made.view().body().id())).body().sourceAvailable()).isTrue();
 });}
 // V97 replaces the pre-workflow artificial freeze seam. Real confirmation/edit/delete is covered by KiemTraSqlIT/RaceSqlIT.
 @Test void artificialFreezeRequiresAnActualCouncilConfirmation(){fixture(f->{var made=service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor());long id=Long.parseLong(made.view().body().id());assertThatThrownBy(()->jdbc.update("UPDATE dbo.hb_nhom_ctdt SET khoa_thanh_vien_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE id=?",id)).hasStackTraceContaining("GROUP_CONFIRMATION_REQUIRED");});}
 @Test void independentConnectionsCannotAcquireTheConfigurationFenceTogether()throws Exception{try(var other=ds.getConnection()){other.setAutoCommit(false);fixture(f->{service.tao(command(f,List.of(f.a())),UUID.randomUUID(),f.actor());assertThat(fence(other)).isEqualTo(-1);});assertThat(fence(other)).isGreaterThanOrEqualTo(0);other.rollback();}}
 private int fence(java.sql.Connection connection){try(var c=connection.prepareStatement("IF @@TRANCOUNT=0 BEGIN TRANSACTION;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'hocbong:configured-groups:1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=100;SELECT @r")){try(var r=c.executeQuery()){r.next();return r.getInt(1);}}catch(java.sql.SQLException e){throw new IllegalStateException(e);}}
}
