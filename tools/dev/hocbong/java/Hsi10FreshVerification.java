import java.nio.file.*;
import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** HSI-T22, exact isolated fresh target. No reset/drop/clean/repair or DEV/test-target fallback. */
public final class Hsi10FreshVerification {
    private static final String DB="ctsv_hocbong_hsi10_fresh_test";
    static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    public static void main(String[] args){try{run(args);}catch(Exception e){System.err.println("HSI10 fresh check failed ["+e.getClass().getSimpleName()+"]: "+e.getMessage());System.exit(1);}}
    static void run(String[] args)throws Exception{
        require(args.length==2&&Set.of("fresh","verify").contains(args[0])&&args[1].matches("[1-9][0-9]{0,4}"),"Explicit mode and port required");
        var versions=new TreeSet<Integer>();try(var files=Files.list(Path.of("src/main/resources/db/migration"))){for(var file:files.filter(p->p.toString().endsWith(".sql")).toList()){
            var m=java.util.regex.Pattern.compile("V([1-9][0-9]*)__.+\\.sql").matcher(file.getFileName().toString());require(m.matches()&&versions.add(Integer.parseInt(m.group(1))),"Unexpected/duplicate source migration");
        }}
        require(versions.size()==67&&versions.first()==1&&versions.last()==67,"This reviewed fresh check covers V1-67; inspect changed main source before extending it");
        var login=new Properties();login.setProperty("integratedSecurity","true");login.setProperty("encrypt","true");login.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+args[1]+";databaseName="+DB+";loginTimeout=5;connectRetryCount=0;socketTimeout=60000",login);
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_hsi10_fresh_owner') FROM sys.databases WHERE database_id=DB_ID()")){
            require(r.next()&&DB.equals(r.getString(1))&&"DEV2022".equals(r.getString(2))&&Objects.equals(r.getString(3),r.getString(4))&&r.getInt(5)==160&&"Vietnamese_100_CI_AS_SC".equals(r.getString(6))&&"ctsv-hocbong-hsi10-fresh-20261202".equals(r.getString(7)),"Fresh DB owner/marker/instance/options mismatch");
        }
        int beforeTables;try(var c=ds.getConnection()){beforeTables=count(c,"SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0");}
        var flyway=Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).baselineOnMigrate(false).load();
        int executed=0;
        if(args[0].equals("fresh")){
            require(beforeTables==0,"Fresh mode requires a genuinely empty owned DB; never resets an initialized DB. Use verify after success");
            executed=flyway.migrate().migrationsExecuted;require(executed==67,"Fresh run must execute exactly V1-67");
        }
        flyway.validate();require(flyway.info().pending().length==0,"Source still has pending migrations");
        var checks=new LinkedHashMap<String,Object>();checks.put("sourceVersions",67);checks.put("initialUserTables",beforeTables);checks.put("migrationsExecuted",executed);
        try(var c=ds.getConnection()){
            require(count(c,"SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1")==67&&count(c,"SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0")==0,"History must contain 67 successful executions");checks.put("flyway","VALIDATED_67");
            require(count(c,"SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.du_lieu_hoc_vu_dong_bo') AND name='du_dieu_kien_tot_nghiep' AND system_type_id=104 AND is_nullable=1")==1,"Graduation column shape");checks.put("graduationNullableBit",true);
            require(count(c,"SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.hoc_phi_sinh_vien_ky') AND name='hoc_phi_da_nop' AND precision=28 AND scale=10 AND is_nullable=0")==1&&count(c,"SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.hoc_phi_sinh_vien_ky') AND name='uq_hoc_phi_nguon_sv_ky' AND is_unique=1 AND has_filter=1")==1,"Exact tuition source/unique present student-semester index");checks.put("foundationTuition",true);
            require(count(c,"SELECT COUNT(*) FROM sys.foreign_keys WHERE name IN('fk_kkht_round_foundation_semester','fk_nganh_quoc_gia_don_vi','fk_kkht_nhom_pham_vi_don_vi') AND is_disabled=0 AND is_not_trusted=0")==3&&count(c,"SELECT COUNT(*) FROM sys.check_constraints WHERE name='ck_kkht_round_semester_domain' AND is_disabled=0 AND is_not_trusted=0")==1,"Canonical domain/hierarchy guards");checks.put("canonicalHierarchyDomain",true);
            require(count(c,"SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.kkht_nhom_pham_vi') AND name='ctdt_json'")==1&&count(c,"SELECT COUNT(*) FROM sys.check_constraints WHERE name='ck_kkht_pham_vi_dot_group_mode' AND is_disabled=0 AND is_not_trusted=0")==1,"Group metadata guards");checks.put("groupScope5",true);
            for(var table:List.of("hb_lan_dong_bo","kkht_ho_so_ky","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan","kkht_hoc_phi_sinh_vien_ky"))require(count(c,"SELECT COUNT(*) FROM dbo.["+table+"]")==0,"Fresh DB must not invent legacy input records");
            require(count(c,"SELECT COUNT(*) FROM sys.triggers WHERE name IN('tr_hb_batch_immutable','tr_kkht_snapshot_hp_immutable','tr_kkht_snapshot_sv_immutable','tr_kkht_tuition_immutable') AND is_disabled=0")==4,"Legacy immutable guards");checks.put("legacyTablesRetainedEmpty",5);checks.put("legacyImmutableTriggers",4);
        }
        var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");
        try{factory.afterPropertiesSet();require(factory.getObject()!=null&&factory.getObject().isOpen(),"Hibernate validation factory");checks.put("hibernate","VALIDATED_FOUNDATION_HB");}finally{factory.destroy();}
        System.out.println("HSI10_FRESH_JSON:"+new ObjectMapper().writeValueAsString(Map.of("task","HSI-10","database",DB,"mode",args[0],"checks",checks)));
    }
    static int count(Connection c,String sql)throws Exception{try(var s=c.createStatement()){s.setQueryTimeout(60);try(var r=s.executeQuery(sql)){require(r.next(),"Missing scalar result");return r.getInt(1);}}}
}
