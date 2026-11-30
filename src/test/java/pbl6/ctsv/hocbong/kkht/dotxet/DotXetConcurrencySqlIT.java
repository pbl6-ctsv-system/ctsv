package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DauVaoDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import static org.assertj.core.api.Assertions.*;

/** HB-T024-013–021/034 on writer0.5: real production wiring/Foundation/JPA and two SQL sessions.
 * Auth actor resolution is fixture supplied; the missing engine remains the production empty proof.
 * Owned committed SYN history stays in the separate guarded race DB, never the rollback test DB.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DotXetConcurrencySqlIT {
    Connection fixtureLease;
    JdbcTemplate jdbc;
    EntityManager em;
    LocalContainerEntityManagerFactoryBean factory;
    TransactionTemplate tx;
    ExecutorService workers;
    final ObjectMapper json=new ObjectMapper();
    static final String MARKER="SYN-HB-REFACTOR-RACE-20261130";
    AnnotationConfigApplicationContext context;
    DauVaoDotXetService dauVao;TruyVanDotXetService truyVan;PhamViService phamVi;
    long phienQuyTacId;
    @BeforeAll void setup() throws Exception {
        var ds=HocBongRaceDatabase.migrate();jdbc=new JdbcTemplate(ds);fixtureLease=ds.getConnection();
        try(var statement=fixtureLease.createStatement();var result=statement.executeQuery("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'ctsv.hocbong.refactor.race-fixtures',@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=5000; SELECT @r")) {
            assertThat(result.next()&&result.getInt(1)>=0).as("exclusive test fixture lease").isTrue();
        }
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());tx=new TransactionTemplate(manager);workers=Executors.newFixedThreadPool(2);
        context=new AnnotationConfigApplicationContext();context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
        context.registerBean(EntityManager.class,()->em);context.registerBean(JdbcTemplate.class,()->jdbc);context.registerBean(ObjectMapper.class,()->json);
        context.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->manager);
        var terms=new FoundationRepository(em,jdbc);context.registerBean(AcademicSemesterSource.class,()->terms);
        context.registerBean(ScholarshipScopeSource.class,()->new ScholarshipScopeRepository(jdbc,terms,json));
        context.registerBean(FoundationAccess.class,()->org.mockito.Mockito.mock(FoundationAccess.class));
        context.registerBean(FoundationRoleAccess.class,()->org.mockito.Mockito.mock(FoundationRoleAccess.class));
        context.register(QuyTacConfiguration.class,DotXetConfiguration.class);context.refresh();
        dauVao=context.getBean(DauVaoDotXetService.class);truyVan=context.getBean(TruyVanDotXetService.class);phamVi=context.getBean(PhamViService.class);
        phienQuyTacId=bootstrap();
    }
    @AfterAll void close() throws Exception {if(workers!=null)workers.shutdownNow();if(context!=null)context.close();if(factory!=null)factory.destroy();if(fixtureLease!=null)fixtureLease.close();}
    @Test void sameActorAndKeyHaveOneCreatedAndOneReplay() throws Exception {
        var f=fixture();UUID key=UUID.randomUUID();var command=command(f,"all",List.of());
        var outcomes=race(()->f.service().tao(command,key,f.first()),()->f.service().tao(command,key,f.first()));
        assertThat(outcomes).allSatisfy(o->assertThat(o.error()).isNull());
        assertThat(outcomes).extracting(o->((DotXetDtos.Created)o.value()).replayed()).containsExactlyInAnyOrder(false,true);
        assertThat(outcomes).extracting(o->((DotXetDtos.Created)o.value()).view().body().id()).containsOnly(((DotXetDtos.Created)outcomes.getFirst().value()).view().body().id());
        assertRoundCount(f,1);assertThat(auditCount(f)).isEqualTo(3);
    }
    @Test void differentActorsCannotCreateRoundTwoBeforeAssessmentCompletes() throws Exception {
        var f=fixture();var command=command(f,"all",List.of());
        var outcomes=race(()->f.service().tao(command,UUID.randomUUID(),f.first()),()->f.service().tao(command,UUID.randomUUID(),f.second()));
        assertOneFailure(outcomes,409,"ROUND_SEQUENCE_NOT_READY");assertRoundCount(f,1);assertThat(auditCount(f)).isEqualTo(3);
    }
    @Test void sameKeyDifferentIntentCannotCreateTwoRounds() throws Exception {
        var f=fixture();UUID key=UUID.randomUUID();
        var outcomes=race(()->f.service().tao(command(f,"all",List.of()),key,f.first()),
            ()->f.service().tao(command(f,"groups",List.of(new PhamViValidator.ProgramKey(f.major(),f.chuongTrinhA()))),key,f.first()));
        assertOneFailure(outcomes,409,"IDEMPOTENCY_KEY_REUSED");assertRoundCount(f,1);assertThat(auditCount(f)).isEqualTo(3);
    }
    @Test void twoScopeUpdatesWithOneTagHaveExactlyOneWinner() throws Exception {
        var f=fixture();var initial=tx.execute(status->f.service().tao(command(f,"all",List.of()),UUID.randomUUID(),f.first()).view());
        long id=Long.parseLong(initial.body().id());
        var outcomes=race(()->f.service().capNhat(id,new DauVaoDotXetValidator.UpdateV3(f.revision(),new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(f.major(),f.chuongTrinhA()))),phienQuyTacId,false,"KHONG_LOC"),initial.etag(),f.first()),
            ()->f.service().capNhat(id,new DauVaoDotXetValidator.UpdateV3(f.revision(),new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(f.major(),f.chuongTrinhB()))),phienQuyTacId,false,"KHONG_LOC"),initial.etag(),f.second()));
        assertOneFailure(outcomes,412,"VERSION_CONFLICT");
        var current=tx.execute(status->f.truyVanDotXet().phamVi(id));assertThat(current.roundEtag()).isNotEqualTo(initial.etag());assertThat(current.phamVi().revision()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=?",Long.class,id)).isEqualTo(2);
        assertThat(auditCount(f)).isEqualTo(4);assertRoundCount(f,1);
    }
    @Test void applicationFenceTimeoutDoesNotLeavePartialCreation() throws Exception {
        var f=fixture();
        try(var holder=jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try(var statement=holder.createStatement()) {
                statement.execute("BEGIN TRANSACTION; DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=1000; IF @r<0 THROW 51939,N'Cannot hold test fence',1;");
                assertThatThrownBy(()->tx.execute(status->f.service().tao(command(f,"all",List.of()),UUID.randomUUID(),f.first())))
                    .isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(503);assertThat(e.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");});
            } finally {holder.rollback();}
        }
        assertRoundCount(f,0);assertThat(auditCount(f)).isZero();
    }
    long bootstrap() throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode body;
        try(var in=getClass().getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){body=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(in);}
        body.put("legalBasis",MARKER+" bootstrap");var command=QuyTacValidator.command(body);
        return tx.execute(status->{
            var roots=jdbc.queryForList("SELECT id FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2 AND ke_thua_tu_id IS NULL",Long.class);
            var service=context.getBean(QuyTacService.class);
            if(roots.isEmpty()){
                assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Long.class)).isZero();
                long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",MARKER+"-bootstrap@example.invalid");
                return Long.parseLong(service.tao(command,new HocBongAccess.Actor(actor,null,role())).body().id());
            }
            assertThat(roots).as("one owned bootstrap, reused without mutating history").hasSize(1);
            var row=(QuyTacDtos.DetailV2)service.get(roots.getFirst()).body();
            assertThat(row.legalBasis()).isEqualTo(command.legalBasis());assertThat(row.decisionNumber()).isEqualTo(command.decisionNumber());
            assertThat(row.conditions()).isEqualTo(command.conditions());assertThat(row.levels()).isEqualTo(command.levels());
            assertThat(row.effectiveFrom()).isEqualTo(command.effectiveFrom().toString());assertThat(row.effectiveTo()).isNull();return roots.getFirst();
        });
    }
    long role(){return jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);}
    Fixture fixture() {
        return tx.execute(status->{
            String code=null;
            for(int y=0;y<100&&code==null;y++)for(String suffix:List.of("10","20")){
                String candidate=String.format(Locale.ROOT,"%02d%s",y,suffix);
                if(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=?",Long.class,candidate)==0){code=candidate;break;}
            }
            assertThat(code).as("free canonical period in 200-slot retained pool; no automatic reset").isNotNull();
            String prefix=MARKER+"-"+UUID.randomUUID().toString().replace("-","");int year=2000+Integer.parseInt(code.substring(0,2));
            String start=year+(code.endsWith("10")?"-09-01":"-02-01");
            long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(?,?,?)",code,prefix,start);
            long first=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",prefix+"-a@example.invalid");
            long second=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",prefix+"-b@example.invalid");
            long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN race Ngành')",prefix);
            long a=program(prefix+"-A",major,term),b=program(prefix+"-B",major,term);
            jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?),(?,?)",prefix+"-A",a,prefix+"-B",b);
            String revision=phamVi.catalog(term,null,null,null,new int[]{0,100}).catalogRevision();
            return new Fixture(term,a,b,major,new HocBongAccess.Actor(first,null,role()),new HocBongAccess.Actor(second,null,role()),dauVao,truyVan,revision);
        });
    }
    long program(String marker,long major,long term){return insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN race CTĐT',?,?,N'CN')",marker,major,term);}
    List<Outcome> race(Supplier<Object> first,Supplier<Object> second) throws Exception {
        var barrier=new CyclicBarrier(2);var sessions=ConcurrentHashMap.<Integer>newKeySet();
        var one=workers.submit(()->invoke(first,barrier,sessions));var two=workers.submit(()->invoke(second,barrier,sessions));
        var results=List.of(one.get(30,TimeUnit.SECONDS),two.get(30,TimeUnit.SECONDS));
        assertThat(sessions).as("distinct real SQL Server sessions").hasSize(2);return results;
    }
    Outcome invoke(Supplier<Object> action,CyclicBarrier barrier,Set<Integer> sessions) {
        try {return tx.execute(status->{
            sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));
            try{barrier.await(5,TimeUnit.SECONDS);}catch(Exception e){throw new IllegalStateException(e);}
            return new Outcome(action.get(),null);
        });}catch(HocBongFailure e){return new Outcome(null,e);}
    }
    DauVaoDotXetValidator.CreateV3 command(Fixture f,String mode,List<PhamViValidator.ProgramKey> pairs){
        var groups="all".equals(mode)?List.of(new PhamViValidator.ProgramKey(f.major(),f.chuongTrinhA()),new PhamViValidator.ProgramKey(f.major(),f.chuongTrinhB())):pairs;
        return new DauVaoDotXetValidator.CreateV3(f.source(),f.revision(),new PhamViValidator.ProgramSelection("groups",groups),phienQuyTacId,false,"KHONG_LOC");
    }
    long insert(String sql,Object...args){return jdbc.queryForObject("DECLARE @ids TABLE(id bigint);"+sql.replace("OUTPUT INSERTED.id","OUTPUT INSERTED.id INTO @ids")+";SELECT id FROM @ids",Long.class,args);}
    long auditCount(Fixture f){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id IN (?,?)",Long.class,f.first().userId(),f.second().userId());}
    void assertRoundCount(Fixture f,long count){assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet r JOIN dbo.hb_anh_xa_ky_nguon m ON m.id=r.anh_xa_ky_nguon_id WHERE m.he_thong_nguon=N'CTSV' AND m.loai_ma=N'ctsv_hoc_ky_id' AND m.ma_ky_nguon=?",Long.class,""+f.source())).isEqualTo(count);}
    void assertOneFailure(List<Outcome> results,int status,String code){assertThat(results).filteredOn(o->o.error()!=null).singleElement().satisfies(o->{assertThat(o.error().status()).isEqualTo(status);assertThat(o.error().code()).isEqualTo(code);});assertThat(results).filteredOn(o->o.error()==null).hasSize(1);}
    record Fixture(long source,long chuongTrinhA,long chuongTrinhB,long major,HocBongAccess.Actor first,HocBongAccess.Actor second,DauVaoDotXetService service,TruyVanDotXetService truyVanDotXet,String revision){}
    record Outcome(Object value,HocBongFailure error){}
}
