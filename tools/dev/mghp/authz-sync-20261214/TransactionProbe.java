import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;


/** Real JPA/JDBC/SQL Server first-command lock probe, guarded clone only; no writes. */
public final class TransactionProbe {
 public static void main(String[] args)throws Exception{
  var ds=UpgradeAuthz.guardedSource();var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);factory.setPackagesToScan("pbl6.ctsv");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.physical_naming_strategy","pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy","hibernate.implicit_naming_strategy","org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy"));
  try{factory.afterPropertiesSet();var jdbc=new JdbcTemplate(ds);var tm=new JpaTransactionManager(factory.getObject());new TransactionTemplate(tm).executeWithoutResult(s->{
   String sql="DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'ctsv:authz:transaction-probe-20261214',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=1000; SELECT @r";
   Integer before=jdbc.queryForObject(sql,Integer.class);System.out.println("REAL_JPA_FIRST_SQL_APPLOCK="+before);
   jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_chinh_sach",Long.class);
   Integer after=jdbc.queryForObject(sql,Integer.class);System.out.println("AFTER_TABLE_READ_APPLOCK="+after);
   if(before==null||before>=0||after==null||after<0)throw new IllegalStateException("Hypothesis not reproduced; do not apply speculative fix");
   System.out.println("REPRODUCED: a trusted in-memory actor removes legacy SELECT, leaving first transaction-owned app lock without a physical SQL transaction. Table read materializes it. Data writes=NONE.");
  });
   if(args.length==1&&"product".equals(args[0])){
    var em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
    var type=Class.forName("pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository");var ctor=type.getDeclaredConstructor(JdbcTemplate.class,com.fasterxml.jackson.databind.ObjectMapper.class,jakarta.persistence.EntityManager.class);ctor.setAccessible(true);Object repo=ctor.newInstance(jdbc,new com.fasterxml.jackson.databind.ObjectMapper(),em);var lock=type.getDeclaredMethod("serializeWrites");lock.setAccessible(true);
    new TransactionTemplate(tm).executeWithoutResult(s->{try{lock.invoke(repo);System.out.println("PRODUCT_CONFIG_FIRST_SQL_LOCK_PASS");}catch(Exception e){throw new IllegalStateException(e);}});
    type=Class.forName("pbl6.ctsv.mghp.repository.backpay.BackpayRepository");ctor=type.getDeclaredConstructor(JdbcTemplate.class);ctor.setAccessible(true);Object backpay=ctor.newInstance(jdbc);var field=type.getDeclaredField("em");field.setAccessible(true);field.set(backpay,em);
    for(var name:List.of("studentLock","operationLock")){var method=type.getDeclaredMethod(name,name.equals("studentLock")?long.class:UUID.class);method.setAccessible(true);new TransactionTemplate(tm).executeWithoutResult(s->{try{method.invoke(backpay,name.equals("studentLock")?987654321L:UUID.fromString("314ec7b4-3191-47d4-8d1d-f5969b289b97"));System.out.println("PRODUCT_BACKPAY_"+name+"_FIRST_SQL_LOCK_PASS");}catch(Exception e){throw new IllegalStateException(e);}});}
   }
  }finally{factory.destroy();}
 }
}
