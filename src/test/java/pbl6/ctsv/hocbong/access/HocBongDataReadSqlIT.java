package pbl6.ctsv.hocbong.access;

import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL transactions/locks/cancellation. Synthetic lock resources only, no persisted fixtures.
 * Auth/Foundation identities are doubles; DEV verifies real providers separately. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HocBongDataReadSqlIT {
    DataSource source;JdbcTemplate jdbc;HocBongAccess access;LocalContainerEntityManagerFactoryBean factory;JpaTransactionManager manager;
    final AuthAccess auth=mock(AuthAccess.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("SYN-HB-TIMEOUT",UUID.randomUUID(),0);
    final String resource="ctsv.hb.test.identity."+UUID.randomUUID();
    @BeforeAll void setup()throws Exception{
        source=ScholarshipTestDatabase.source();Flyway.configure().dataSource(source).cleanDisabled(true).load().validate();
        jdbc=new JdbcTemplate(source);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(source);factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(source);manager.afterPropertiesSet();
        FoundationAccess identity=(p,online,capability)->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            lock(resource);return new FoundationAccess.Identity(301,null,p);
        };
        FoundationRoleAccess roles=(u,m,r)->Optional.of(new FoundationRoleAccess.ActiveRole(74));
        when(auth.requireCtsvAccess(principal,principal.accountId())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("no nested Auth connection").isFalse();return new AuthAccess.State(principal.accountId(),true,"0",true);});
        access=new HocBongAccess(manager,identity,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port());
    }
    void lock(String name){lock(name,1000);}
    void lock(String name,int timeout){
        Integer result=jdbc.queryForObject("""
            DECLARE @result int,@unused bigint;
            IF @@TRANCOUNT=0 SELECT TOP(0) @unused=id FROM dbo.nguoi_dung;
            EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=?;
            SELECT @result
            """,Integer.class,name,timeout);
        assertThat(result).isNotNull().isGreaterThanOrEqualTo(0);
    }
    @AfterAll void close(){if(factory!=null)factory.destroy();}
    @Test void sameIdentityCanAuthorizeWhileSourceReadIsHeld()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        var heavy=executor.submit(()->access.docDuLieu(auth,principal,()->{
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.tables",Integer.class)).isPositive();entered.countDown();
            try{if(!release.await(8,TimeUnit.SECONDS))throw new AssertionError("test did not release read");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}return "facts";
        }));
        try{assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();var light=executor.submit(()->access.execute(new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,null),true,a->"menu"));assertThat(light.get(3,TimeUnit.SECONDS)).isEqualTo("menu");assertThat(heavy.isDone()).isFalse();}
        finally{release.countDown();executor.shutdown();}
        assertThat(heavy.get(5,TimeUnit.SECONDS)).isEqualTo("facts");
    }
    @Test void sourceSqlTimeoutRollsBackAndReturnsTheReadPermit()throws Exception{
        String sourceResource=resource+".source";
        assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{lock(sourceResource);jdbc.execute("WAITFOR DELAY '00:00:20'");return "must not be returned";}))
            .isInstanceOfAny(QueryTimeoutException.class,TransactionTimedOutException.class);
        new TransactionTemplate(manager).execute(s->{lock(sourceResource,0);return null;});
        var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        Callable<String> read=()->access.docDuLieu(auth,principal,()->{entered.countDown();try{if(!release.await(8,TimeUnit.SECONDS))throw new AssertionError("test did not release read");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}return "recovered";});
        var first=executor.submit(read);var second=executor.submit(read);
        try{assertThat(entered.await(5,TimeUnit.SECONDS)).as("both read permits restored after timeout").isTrue();}finally{release.countDown();executor.shutdown();}
        assertThat(first.get(5,TimeUnit.SECONDS)).isEqualTo("recovered");assertThat(second.get(5,TimeUnit.SECONDS)).isEqualTo("recovered");
        String menu=access.execute(new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,null),true,a->"menu");assertThat(menu).isEqualTo("menu");
    }
}
