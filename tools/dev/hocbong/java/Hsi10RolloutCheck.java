import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.zip.ZipFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Read-only HSI-10 source/JAR/history/preservation inventory. No migrate/repair/clean/DDL/seed. */
public final class Hsi10RolloutCheck {
    private static final List<String> PROTECTED=List.of("hb_hoc_ky","hb_anh_xa_ky_nguon","kkht_dot_xet","kkht_pham_vi_dot","kkht_nhom_pham_vi","kkht_phien_ban_quy_tac","hb_nhat_ky","hb_to_hop_dao_tao","hoc_ky","khoa_hoc","don_vi","nganh_noi_bo","nganh_quoc_gia","chuong_trinh_dao_tao","sinh_vien","nguoi_dung","vai_tro","du_lieu_hoc_vu_dong_bo","diem_ky_hoc","hoc_phan","hoc_phi_sinh_vien_ky","hb_lan_dong_bo","kkht_ho_so_ky","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan","kkht_hoc_phi_sinh_vien_ky");
    private static final String LEGACY="'hb_lan_dong_bo','kkht_ho_so_ky','kkht_snapshot_sinh_vien','kkht_snapshot_hoc_phan','kkht_hoc_phi_sinh_vien_ky'";
    private static final List<String> AUTH=List.of("TaiKhoan","VaiTro","ChucNang","TaiKhoan_VaiTro","VaiTro_ChucNang","LienKetHoSo","phan_quyen_nguoi_dung","quyen","vai_tro_tran_quyen","vai_tro_quyen","phan_quyen_nguoi_dung_tu_choi","authz_catalog_meta");
    private static final Set<String> AUTH_ACTIVITY=Set.of("PhienBanToken","ThoiDiemCapNhat","PhienBan");
    static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    static String hash(byte[] data)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
    public static void main(String[] args){try{run(args);}catch(Exception e){System.err.println("HSI10 read check failed ["+e.getClass().getSimpleName()+"]: "+e.getMessage());System.exit(1);}}
    static void run(String[] args)throws Exception{
        require(args.length==2&&Set.of("Test","Dev").contains(args[0])&&args[1].matches("[1-9][0-9]{0,4}"),"Fixed target and port required");
        String db=args[0].equals("Test")?"ctsv_hocbong_test":"ctsv_dev",property=args[0].equals("Test")?"hoc_bong_test_owner":"ctsv_dev_owner",marker=args[0].equals("Test")?"ctsv-hoc-bong-t01-20261119":"ctsv-local-dev-v1";
        var manifest=new TreeMap<Integer,Map<String,String>>();
        try(var files=Files.list(Path.of("src/main/resources/db/migration"))){for(var file:files.filter(p->p.getFileName().toString().endsWith(".sql")).toList()){
            var name=file.getFileName().toString();var m=java.util.regex.Pattern.compile("V([1-9][0-9]*)__.+\\.sql").matcher(name);require(m.matches(),"Unexpected migration filename");
            int version=Integer.parseInt(m.group(1));require(manifest.put(version,Map.of("script",name,"sha256",hash(Files.readAllBytes(file))))==null,"Duplicate source migration version");
        }}
        require(!manifest.isEmpty()&&manifest.size()==manifest.lastKey(),"Source migration gap");
        try(var jar=new ZipFile("target/ctsv-0.0.1-SNAPSHOT.jar")){
            long count=jar.stream().filter(e->e.getName().startsWith("BOOT-INF/classes/db/migration/")&&e.getName().endsWith(".sql")).count();require(count==manifest.size(),"JAR migration count differs from source");
            for(var value:manifest.values()){var entry=jar.getEntry("BOOT-INF/classes/db/migration/"+value.get("script"));require(entry!=null,"Migration missing from JAR");try(var in=jar.getInputStream(entry)){require(value.get("sha256").equals(hash(in.readAllBytes())),"JAR migration SQL differs from source");}}
        }
        var ds=guardedSource(args[0],args[1]);
        var flyway=Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).baselineOnMigrate(false).load();flyway.validate();require(flyway.info().pending().length==0,"Pending migrations; read-only check will not apply them");
        // Map.of iteration order can differ between JVMs; reports/hashes must be canonical across invocations.
        var json=new ObjectMapper().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true);
        var result=new LinkedHashMap<String,Object>();result.put("task","HSI-10");result.put("database",db);result.put("sourceMigrations",manifest);result.put("sourceDigest",hash(json.writeValueAsBytes(manifest)));result.put("flyway","VALIDATED_NO_PENDING");result.put("jarSqlBytes","MATCH");
        try(var c=ds.getConnection()){
            var history=rows(c,"SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank");
            require(history.size()==manifest.size(),"Unexpected history length");result.put("historyCount",history.size());result.put("historyDigest",hash(json.writeValueAsBytes(history)));
            var projections=new LinkedHashMap<String,Object>();for(var table:PROTECTED)projections.put(table,tableFingerprint(c,table,Set.of()));result.put("protectedProjections",projections);
            var auth=new LinkedHashMap<String,Object>();for(var table:AUTH)auth.put(table,tableFingerprint(c,table,table.equals("TaiKhoan")?AUTH_ACTIVITY:Set.of()));result.put("stableAuth",auth);
            result.put("fingerprintFormat","jdbc-full-text-pk-sha256-v1");
            var foreignKeys=rows(c,"SELECT f.name,OBJECT_NAME(f.parent_object_id),OBJECT_NAME(f.referenced_object_id),f.is_disabled,f.is_not_trusted FROM sys.foreign_keys f WHERE OBJECT_NAME(f.parent_object_id) IN("+LEGACY+") OR OBJECT_NAME(f.referenced_object_id) IN("+LEGACY+") ORDER BY f.name");
            require(!foreignKeys.isEmpty()&&foreignKeys.stream().allMatch(row->"0".equals(row.get(3))&&"0".equals(row.get(4))),"Legacy foreign keys disabled or untrusted");result.put("legacyForeignKeys",foreignKeys);
            result.put("legacyForeignKeyColumns",rows(c,"SELECT f.name,ic.constraint_column_id,pc.name,rc.name,f.delete_referential_action_desc,f.update_referential_action_desc FROM sys.foreign_keys f JOIN sys.foreign_key_columns ic ON ic.constraint_object_id=f.object_id JOIN sys.columns pc ON pc.object_id=ic.parent_object_id AND pc.column_id=ic.parent_column_id JOIN sys.columns rc ON rc.object_id=ic.referenced_object_id AND rc.column_id=ic.referenced_column_id WHERE OBJECT_NAME(f.parent_object_id) IN("+LEGACY+") OR OBJECT_NAME(f.referenced_object_id) IN("+LEGACY+") ORDER BY f.name,ic.constraint_column_id"));
            var triggers=rows(c,"SELECT t.name,OBJECT_NAME(t.parent_id),t.is_disabled,OBJECT_DEFINITION(t.object_id) FROM sys.triggers t WHERE OBJECT_NAME(t.parent_id) IN("+LEGACY+") ORDER BY t.name");
            var expectedTriggers=new HashSet<>(Set.of("tr_hb_batch_immutable","tr_kkht_snapshot_sv_immutable","tr_kkht_snapshot_hp_immutable"));
            if(!retiredByNctdt07(c))expectedTriggers.add("tr_kkht_tuition_immutable");
            require(triggers.stream().map(row->row.getFirst()).collect(java.util.stream.Collectors.toSet()).equals(expectedTriggers)
                &&triggers.stream().allMatch(row->"0".equals(row.get(2))),"Legacy immutable triggers missing or disabled");result.put("legacyTriggers",triggers);
            for(var trigger:triggers){require(trigger.get(3)!=null,"Missing trigger definition visibility");trigger.set(3,hash(((String)trigger.get(3)).getBytes(StandardCharsets.UTF_8)));}
        }
        System.out.println("HSI10_RESULT_JSON:"+json.writeValueAsString(result));
    }
    static SimpleDriverDataSource guardedSource(String target,String port)throws Exception{
        require(Set.of("Test","Dev").contains(target)&&port.matches("[1-9][0-9]{0,4}"),"Fixed target and port required");
        String db=target.equals("Test")?"ctsv_hocbong_test":"ctsv_dev",property=target.equals("Test")?"hoc_bong_test_owner":"ctsv_dev_owner",marker=target.equals("Test")?"ctsv-hoc-bong-t01-20261119":"ctsv-local-dev-v1";
        var options=new Properties();options.setProperty("integratedSecurity","true");options.setProperty("encrypt","true");options.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+db+";loginTimeout=5;connectRetryCount=0;socketTimeout=60000",options);
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'"+property+"') FROM sys.databases WHERE database_id=DB_ID()")){
            require(r.next()&&db.equals(r.getString(1))&&"DEV2022".equals(r.getString(2))&&Objects.equals(r.getString(3),r.getString(4))&&r.getInt(5)==160&&"Vietnamese_100_CI_AS_SC".equals(r.getString(6))&&marker.equals(r.getString(7)),"DB/instance/owner/marker/options mismatch");
        }return ds;
    }
    static boolean retiredByNctdt07(Connection c)throws Exception{
        var proof=rows(c,"SELECT version FROM dbo.flyway_schema_history WHERE version=N'93' AND script=N'V93__hoc_bong_retire_legacy_scope_and_tuition.sql' AND success=1 AND OBJECT_ID(N'dbo.nganh_noi_bo',N'U') IS NULL AND OBJECT_ID(N'dbo.kkht_hoc_phi_sinh_vien_ky',N'U') IS NULL");
        return proof.size()==1;
    }
    static Map<String,Object> tableFingerprint(Connection c,String table,Set<String> excludedValues)throws Exception{
        // Explicit retirement is different from an empty table or an unexpectedly missing protected table.
        if(Set.of("nganh_noi_bo","kkht_hoc_phi_sinh_vien_ky").contains(table))try(var p=c.prepareStatement("SELECT OBJECT_ID(?,N'U')")){
            p.setString(1,"dbo."+table);try(var r=p.executeQuery()){require(r.next(),"Missing metadata result");if(r.getObject(1)==null){require(retiredByNctdt07(c),"Protected table missing without verified V93 retirement");return Map.of("status","RETIRED_BY_NCTDT07");}}
        }
        var columns=rows(c,"SELECT col.name FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns col ON col.object_id=ic.object_id AND col.column_id=ic.column_id WHERE i.object_id=OBJECT_ID(N'dbo."+table+"') AND i.is_primary_key=1 ORDER BY ic.key_ordinal");
        require(!columns.isEmpty(),"Protected table has no stable primary key: "+table);
        var order=columns.stream().map(row->"["+((String)row.getFirst()).replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(","));
        return queryFingerprint(c,"SELECT * FROM dbo.["+table+"] ORDER BY "+order,excludedValues);
    }
    static Map<String,Object> queryFingerprint(Connection c,String sql,Set<String> excludedValues)throws Exception{
        var digest=MessageDigest.getInstance("SHA-256");long count=0;
        try(var s=c.createStatement()){s.setQueryTimeout(60);try(var r=s.executeQuery(sql)){
            var m=r.getMetaData();for(int i=1;i<=m.getColumnCount();i++)value(digest,m.getColumnName(i)+"|"+m.getColumnTypeName(i)+"|"+m.getPrecision(i)+"|"+m.getScale(i)+"|"+m.isNullable(i));
            while(r.next()){digest.update((byte)2);count++;for(int i=1;i<=m.getColumnCount();i++)if(!excludedValues.contains(m.getColumnName(i)))value(digest,r.getString(i));}
        }}return Map.of("count",count,"sha256",HexFormat.of().formatHex(digest.digest()));
    }
    static void value(MessageDigest digest,String text){
        if(text==null){digest.update((byte)0);return;}digest.update((byte)1);var bytes=text.getBytes(StandardCharsets.UTF_8);digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);
    }
    static List<List<Object>> rows(Connection c,String sql)throws Exception{
        var values=new ArrayList<List<Object>>();try(var s=c.createStatement()){s.setQueryTimeout(60);try(var r=s.executeQuery(sql)){while(r.next()){var row=new ArrayList<Object>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.add(r.getString(i));values.add(row);}}}return values;
    }
}
