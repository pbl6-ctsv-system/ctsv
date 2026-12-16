package pbl6.ctsv.shcn.thongbaodot;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.autoconfigure.*;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.PreparedPlan;
import static org.assertj.core.api.Assertions.*;

/** REAL SQL/JPA, every synthetic fixture rolls back. No migration/seed/reset, no network file/CA calls. */
@EnabledIf("enabled") @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ThongBaoDotSqlIT {
 static boolean enabled(){return Boolean.getBoolean("shcn.cv08.sql.dev.enabled");}
 AnnotationConfigApplicationContext context;JdbcTemplate jdbc;EntityManager em;TransactionTemplate tx;ThongBaoDotRepository repo;DotRepository dots;MauRepository templates;long user,file,provider;
 @TestConfiguration(proxyBeanMethods=false) @ImportAutoConfiguration({HibernateJpaAutoConfiguration.class,JdbcTemplateAutoConfiguration.class,TransactionAutoConfiguration.class}) @Import(pbl6.ctsv.drl.config.DrlConfiguration.class) static class SqlConfig{}
 @BeforeAll void setup(){
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified P00_SQL_PORT required");var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
  var source=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;connectRetryCount=0;loginTimeout=5;socketTimeout=30000",props);var check=new JdbcTemplate(source);
  var meta=check.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
  assertThat(meta).containsEntry("dbname","ctsv_dev").containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","ctsv-local-dev-v1");assertThat(((Number)meta.get("compatibility_level")).intValue()).isEqualTo(160);
  var flyway=Flyway.configure().dataSource(source).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("81");
  context=new AnnotationConfigApplicationContext();TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","spring.flyway.enabled=false").applyTo(context);AutoConfigurationPackages.register(context,"pbl6.ctsv");context.registerBean(DataSource.class,()->source);context.register(SqlConfig.class);context.refresh();
  jdbc=context.getBean(JdbcTemplate.class);em=SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));tx=new TransactionTemplate(context.getBean(JpaTransactionManager.class));repo=new ThongBaoDotRepository(em,jdbc);dots=new DotRepository(em,jdbc,new ObjectMapper());templates=new MauRepository(em,jdbc,new ObjectMapper());
  user=Objects.requireNonNull(jdbc.queryForObject("SELECT TOP(1) id FROM dbo.nguoi_dung WHERE dang_hoat_dong=1 ORDER BY id",Long.class));file=Objects.requireNonNull(jdbc.queryForObject("SELECT TOP(1) id FROM dbo.tep_dinh_kem WHERE trang_thai_luu_tru='available' ORDER BY id",Long.class));provider=Objects.requireNonNull(jdbc.queryForObject("SELECT TOP(1) id FROM dbo.he_thong_ngoai WHERE dang_hoat_dong=1 ORDER BY id",Long.class));
 }
 @AfterAll void close(){if(context!=null)context.close();}
 long insert(String sql,Object...args){return Objects.requireNonNull(jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args));}
 long fixture(){String key="CV08-"+UUID.randomUUID().toString().substring(0,10);long assignment=insert("INSERT shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc,phien_ban,trang_thai,ma_nguoi_tong_hop,ngay_tao,ngay_cap_nhat) VALUES(?,1,'NHAP','CV08-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",key);long round=insert("INSERT shcn.shcn_dot_sinh_hoat(ma_hoc_ky,ten_dot,ma_danh_sach_phan_cong_tong_hop,tiet_uu_tien_dau,tiet_uu_tien_cuoi,trang_thai,ma_nguoi_tao,ngay_tao,ngay_cap_nhat) VALUES(?,N'CV08 synthetic rollback',?,11,12,'NHAP','CV08-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",key,assignment);dots.find(round,true);templates.save(round,new Input(new byte[8],"Biên bản",TemplateDictionary.defaults()),"CV08-SYN",OffsetDateTime.now(ZoneOffset.UTC));return round;}
 ThongBaoDotRepository.Stored save(long dot){return repo.save(dot,"CV08 synthetic","CV08-SYN",user,file,"a".repeat(64),2,OffsetDateTime.now(ZoneOffset.UTC));}
 void rollback(Runnable run){tx.executeWithoutResult(s->{s.setRollbackOnly();run.run();});}
 @Test void CV08_SQL_01_regenerationAppendsDocumentVersionAndTouchesBothCasRoots(){rollback(()->{long dot=fixture();byte[] before=dots.find(dot,true).getPhienBanGhi();var a=save(dot);byte[] first=a.root().getPhienBanGhi();var b=save(dot);assertThat(b.root().getId()).isEqualTo(a.root().getId());assertThat(b.root().getPhienBan()).isEqualTo(1);assertThat(b.documentRevision()).isEqualTo(2);assertThat(b.root().getPhienBanGhi()).isNotEqualTo(first);assertThat(dots.find(dot,true).getPhienBanGhi()).isNotEqualTo(before);assertThat(repo.list(dot)).hasSize(1);});}
 @Test void CV08_SQL_02_submissionAndAuditRollBackTogetherOnFailure(){
  long before=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.yeu_cau_ky",Long.class);long notices=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_thong_bao_dot",Long.class);
  assertThatThrownBy(()->tx.executeWithoutResult(s->{long dot=fixture();var n=save(dot);repo.submit(dot,n,n.root().getPhienBanGhi(),user,new PreparedPlan("TEST",provider,UUID.randomUUID()),OffsetDateTime.now(ZoneOffset.UTC));repo.audit(user,"SHCN_CV08_ROLLBACK_TEST",n.root().getId());assertThat(repo.find(dot,n.root().getId()).root().getTrangThai()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");assertThat(jdbc.queryForObject("SELECT so_trang FROM dbo.buoc_ky WHERE yeu_cau_ky_id=(SELECT id FROM dbo.yeu_cau_ky WHERE phien_ban_van_ban_id=?)",Integer.class,n.documentVersion())).isEqualTo(2);throw new IllegalStateException("CV08 synthetic rollback");})).isInstanceOf(IllegalStateException.class).hasMessage("CV08 synthetic rollback");
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.yeu_cau_ky",Long.class)).isEqualTo(before);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM shcn.shcn_thong_bao_dot",Long.class)).isEqualTo(notices);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong='SHCN_CV08_ROLLBACK_TEST'",Long.class)).isZero();
 }
 @Test void CV08_SQL_03_deletingDraftRetainsDocumentAndDeniesDetachedFile(){rollback(()->{long dot=fixture();var n=save(dot);assertThat(repo.visibleFile(file,true)).isTrue();assertThat(repo.visibleFile(file,false)).isFalse();repo.delete(n,n.root().getPhienBanGhi());assertThat(repo.list(dot)).isEmpty();assertThat(repo.ownsFile(file)).isTrue();assertThat(repo.visibleFile(file,true)).isFalse();});}
 @Test void CV08_SQL_04_returnedNoticeKeepsLockedHistoryAndGetsNextBusinessVersion(){rollback(()->{long dot=fixture();var first=save(dot);repo.submit(dot,first,first.root().getPhienBanGhi(),user,new PreparedPlan("TEST",provider,UUID.randomUUID()),OffsetDateTime.now(ZoneOffset.UTC));jdbc.update("UPDATE shcn.shcn_thong_bao_dot SET trang_thai='BI_TRA_LAI',ma_nguoi_duyet_ky='CV08-SYN',ngay_duyet_ky=SYSDATETIMEOFFSET(),ly_do_tra_lai=N'CV08 return' WHERE id=?",first.root().getId());jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='BI_TRA_LAI' WHERE id=?",dot);em.clear();dots.find(dot,true);var next=save(dot);assertThat(next.root().getPhienBan()).isEqualTo(2);assertThat(next.root().getMaHoSoTaiLieu()).isNotEqualTo(first.root().getMaHoSoTaiLieu());assertThat(repo.list(dot)).hasSize(2);assertThat(jdbc.queryForObject("SELECT thoi_diem_chot FROM dbo.phien_ban_van_ban WHERE id=?",OffsetDateTime.class,first.documentVersion())).isNotNull();});}
 @Test void CV08_SQL_05_administrativeReferenceUpdatesApprovedRoundWithoutChangingTemplateSections(){rollback(()->{long dot=fixture();jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_DUYET_KY' WHERE id=?",dot);em.clear();var root=dots.find(dot,true);var before=templates.sections(templates.find(dot).id());templates.patchAdministrative(dot,root.getPhienBanGhi(),new HanhChinh("BM_CNL_01","BIÊN BẢN SINH HOẠT CHỦ NHIỆM","","Phòng Công tác Sinh viên","Thông báo CV08 synthetic"),"CV08-SYN",OffsetDateTime.now(ZoneOffset.UTC));assertThat(templates.administrative(templates.find(dot)).canCuThongBao()).isEqualTo("Thông báo CV08 synthetic");assertThat(templates.sections(templates.find(dot).id())).isEqualTo(before);assertThat(dots.find(dot,true).getTrangThai()).isEqualTo("DA_DUYET_KY");});}
}
