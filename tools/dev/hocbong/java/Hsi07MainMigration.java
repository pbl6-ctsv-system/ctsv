import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** One invocation only: fill main's V66 gap without reapplying V67 or rewriting history. */
public final class Hsi07MainMigration {
    static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    public static void main(String[] args)throws Exception{
        require(args.length==3&&Set.of("Test","Dev").contains(args[0])&&Set.of("plan","apply").contains(args[1])&&args[2].matches("[1-9][0-9]{0,4}"),"Fixed target/mode/port required");
        String db=args[0].equals("Test")?"ctsv_hocbong_test":"ctsv_dev",property=args[0].equals("Test")?"hoc_bong_test_owner":"ctsv_dev_owner",marker=args[0].equals("Test")?"ctsv-hoc-bong-t01-20261119":"ctsv-local-dev-v1";
        String script="V66__authz_remove_unused_aux_permissions.sql";
        require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of("src/main/resources/db/migration",script)))).equals("4915a84b079c9433e1b1083e15505fc96f921aad29afb48414f5e3c32f6a7795"),"Main V66 source bytes changed");
        var properties=new Properties();properties.setProperty("integratedSecurity","true");properties.setProperty("encrypt","true");properties.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+args[2]+";databaseName="+db+";loginTimeout=5;connectRetryCount=0",properties);
        List<String> before;Map<String,String> dataBefore;
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'"+property+"') FROM sys.databases WHERE database_id=DB_ID()")){
            require(r.next()&&db.equals(r.getString(1))&&"DEV2022".equals(r.getString(2))&&Objects.equals(r.getString(3),r.getString(4))&&r.getInt(5)==160&&"Vietnamese_100_CI_AS_SC".equals(r.getString(6))&&marker.equals(r.getString(7)),"DB/instance/owner/marker/options guard");
        }
        try(var c=ds.getConnection()){before=history(c);dataBefore=projections(c);}
        var config=Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).baselineOnMigrate(false);
        var flyway=config.outOfOrder(true).target("67").load();var pending=flyway.info().pending();
        if(pending.length==0){require(before.size()==67,"Expected complete V1-67 history");flyway.validate();System.out.println("HSI07 "+db+" ALREADY_APPLIED: writes0, history67");return;}
        require(before.size()==66&&pending.length==1&&"66".equals(pending[0].getVersion().toString())&&script.equals(pending[0].getScript()),"Only missing main V66 after existing V67 is supported");
        if(args[1].equals("plan")){System.out.println("HSI07 "+db+" PLAN_ONLY: missing V66; existing66 history rows and "+dataBefore.size()+" table projections; no writes");return;}
        require(flyway.migrate().migrationsExecuted==1,"Expected exactly V66");flyway.validate();
        try(var c=ds.getConnection()){var after=history(c);require(after.size()==67&&after.subList(0,66).equals(before),"Prior execution metadata changed");require(dataBefore.equals(projections(c)),"Data outside V66's four Auth catalog tables changed");}
        Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).baselineOnMigrate(false).load().validate();
        System.out.println("HSI07 "+db+" APPLIED V66 only: history prefix66 preserved; "+dataBefore.size()+" table count/checksum projections preserved; default Flyway validate PASS");
    }
    static List<String> history(Connection c)throws SQLException{
        var rows=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank")){
            while(r.next()){var row=new StringBuilder();for(int i=1;i<=10;i++){String value=r.getString(i);row.append(value==null?-1:value.length()).append(':').append(value).append('|');}rows.add(row.toString());}
        }return rows;
    }
    static Map<String,String> projections(Connection c)throws SQLException{
        var names=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID('dbo') AND name NOT IN('flyway_schema_history','quyen','vai_tro_quyen','vai_tro_tran_quyen','authz_catalog_meta') ORDER BY name")){while(r.next())names.add(r.getString(1));}
        var values=new TreeMap<String,String>();for(var name:names)try(var s=c.createStatement()){s.setQueryTimeout(60);try(var r=s.executeQuery("SELECT COUNT_BIG(*),CHECKSUM_AGG(BINARY_CHECKSUM(*)) FROM dbo.["+name.replace("]","]]")+"]")){r.next();values.put(name,r.getString(1)+":"+r.getString(2));}}return values;
    }
}
