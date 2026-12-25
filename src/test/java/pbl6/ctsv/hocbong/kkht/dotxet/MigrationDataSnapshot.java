package pbl6.ctsv.hocbong.kkht.dotxet;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Compare exactly the columns present before upgrade; added nullable columns are intentional DDL. */
final class MigrationDataSnapshot {
    private final Map<String,List<String>> columns=new TreeMap<>();
    MigrationDataSnapshot(JdbcTemplate jdbc,List<String> tables){for(String table:tables)columns.put(table,jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table));}
    Map<String,String> fingerprints(JdbcTemplate jdbc)throws Exception{
        var result=new TreeMap<String,String>();for(var entry:columns.entrySet()){
            String table=entry.getKey();var names=entry.getValue();String projection=names.stream().map(MigrationDataSnapshot::quoted).collect(java.util.stream.Collectors.joining(","));
            String value=jdbc.queryForObject("SELECT COALESCE((SELECT "+projection+" FROM dbo."+quoted(table)+(names.contains("id")?" ORDER BY id":"")+" FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class);
            result.put(table,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))));
        }return result;
    }
    private static String quoted(String name){return "["+name.replace("]","]]")+"]";}
}
