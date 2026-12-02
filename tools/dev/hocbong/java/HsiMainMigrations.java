import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** One controlled out-of-order application of the two exact migrations merged in main3fa3ff0.
 * This does not enable outOfOrder in application configuration or rewrite history/checksums. */
public final class HsiMainMigrations {
    static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    public static void main(String[] args){
        try{run(args);}catch(Exception e){
            System.err.println("HSI main migration check failed ["+e.getClass().getSimpleName()+"]: "+e.getMessage());System.exit(1);
        }
    }
    static void run(String[] args)throws Exception{
        require(args.length==3&&Set.of("Test","Dev").contains(args[0])&&Set.of("plan","apply").contains(args[1])&&args[2].matches("[1-9][0-9]{0,4}"),"fixed target/mode/port required");
        String db=args[0].equals("Test")?"ctsv_hocbong_test":"ctsv_dev";
        String property=args[0].equals("Test")?"hoc_bong_test_owner":"ctsv_dev_owner",marker=args[0].equals("Test")?"ctsv-hoc-bong-t01-20261119":"ctsv-local-dev-v1";
        var expected=Map.of("60",1878789899,"61",-864669631);
        var names=Map.of("60","V60__authz_m1_schema.sql","61","V61__authz_m2_standby_catalogue.sql");
        var sha=Map.of("60","6C466C783A284AE65B121873B97CA78A512BF94C31EAA31BC329F9A9E71C3800","61","2F26D534E5BC958DFD13BD644244638D3A89D95E8238C48D8662BD4A6F01C251");
        for(var version:expected.keySet())try(var in=HsiMainMigrations.class.getResourceAsStream("/db/migration/"+names.get(version))){
            require(in!=null&&HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(in.readAllBytes())).equals(sha.get(version)),"build resources differ from approved main");
        }
        var login=new Properties();login.setProperty("integratedSecurity","true");login.setProperty("encrypt","true");login.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+args[2]+";databaseName="+db+";loginTimeout=5;connectRetryCount=0",login);
        List<String> before;
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'"+property+"') FROM sys.databases WHERE database_id=DB_ID()")){
            require(r.next()&&db.equals(r.getString(1))&&"DEV2022".equals(r.getString(2))&&Objects.equals(r.getString(3),r.getString(4))&&r.getInt(5)==160&&"Vietnamese_100_CI_AS_SC".equals(r.getString(6))&&marker.equals(r.getString(7)),"DB ownership guard");
        }
        try(var c=ds.getConnection()){before=history(c);}
        var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).outOfOrder(true).target(MigrationVersion.fromVersion("64")).load();
        var pending=flyway.info().pending();
        if(pending.length==0){flyway.validate();require(before.size()==64,"expected complete64 history");System.out.println("HSI MAIN ALREADY_APPLIED: writes0, history64");return;}
        require(pending.length==2,"only the two main reservations may be pending");
        for(var item:pending){var version=item.getVersion().toString();require(expected.containsKey(version)&&Objects.equals(expected.get(version),item.getChecksum())&&names.get(version).equals(item.getScript()),"unexpected pending SQL/version/checksum");}
        require(before.size()==62,"expected62 prior applied migrations");
        if(args[1].equals("plan")){System.out.println("HSI MAIN PLAN_ONLY: pending main60/61; existing HSI62/63/64 retained; no writes");return;}
        var result=flyway.migrate();require(result.migrationsExecuted==2,"expected exactly two main migrations");flyway.validate();
        try(var c=ds.getConnection()){var after=history(c);require(after.size()==64&&after.subList(0,62).equals(before),"prior execution metadata changed");}
        // Verify normal application defaults also validate once the controlled gap has been filled.
        Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        System.out.println("HSI MAIN APPLIED: main60/61 only, preserved62 prior history rows; default validate PASS");
    }
    static List<String> history(Connection c)throws SQLException{
        var rows=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank")){
            while(r.next()){var row=new StringBuilder();for(int i=1;i<=10;i++){String value=r.getString(i);row.append(value==null?-1:value.length()).append(':').append(value).append('|');}rows.add(row.toString());}
        }return rows;
    }
}
