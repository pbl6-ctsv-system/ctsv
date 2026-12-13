package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** V96 upgrade, not fresh-install evidence. Only owner-marked existing targets; no reset/clean/drop. */
class KiemTraMigrationSqlIT {
    static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules();
    static final Path SCRIPT=Path.of("src/main/resources/db/migration/V97__hoc_bong_council_review_and_effectivity.sql");
    record Projection(String table,String columns,String sort,String where,String hash) {}
    record Baseline(List<Projection> projections,String history,long catalog,long maxPermission,String backup,String scriptHash) {}
    static String quote(String name) {
        if (!name.matches("[A-Za-z0-9_]+")) throw new IllegalStateException("Unexpected SQL identifier");
        return "["+name+"]";
    }
    static String digest(JdbcTemplate j,Projection p) {
        return j.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT "+p.columns()+" FROM dbo."+quote(p.table())+p.where()+" ORDER BY "+p.sort()+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2)",String.class);
    }
    static List<Projection> capture(JdbcTemplate j,long max) {
        var rows=new ArrayList<Projection>();
        for (String table:j.queryForList("SELECT name FROM sys.tables t WHERE schema_id=SCHEMA_ID('dbo') AND name NOT IN('flyway_schema_history','authz_catalog_meta') AND EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=t.object_id AND i.is_primary_key=1) ORDER BY name",String.class)) {
            String columns=j.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table).stream().map(KiemTraMigrationSqlIT::quote).collect(java.util.stream.Collectors.joining(","));
            String sort=j.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal",String.class,"dbo."+table).stream().map(KiemTraMigrationSqlIT::quote).collect(java.util.stream.Collectors.joining(","));
            String where=table.equals("quyen")?" WHERE id<="+max:Set.of("vai_tro_tran_quyen","vai_tro_quyen").contains(table)?" WHERE quyen_id<="+max:"";
            var p=new Projection(table,columns,sort,where,null);rows.add(new Projection(table,columns,sort,where,digest(j,p)));
        } return List.copyOf(rows);
    }
    static String history(JdbcTemplate j) { return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=96 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class); }
    static void verify(JdbcTemplate j,Baseline b,boolean upgraded) {
        for(var p:b.projections()) assertThat(digest(j,p)).as(p.table()).isEqualTo(p.hash());
        assertThat(history(j)).isEqualTo(b.history());
        assertThat(j.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class)).isEqualTo(b.catalog()+(upgraded?1:0));
    }
    static void dry(DataSource ds) throws Exception {
        try(var c=ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                for(String batch:Files.readString(SCRIPT).split("(?im)^GO\\s*$")) if(!batch.isBlank())try(var s=c.createStatement()){s.setQueryTimeout(60);s.execute(batch);}
                try(var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM sys.indexes WHERE name=N'uq_hb_final_effective_student_semester' AND is_unique=1 AND has_filter=1")) { assertThat(r.next()).isTrue(); assertThat(r.getInt(1)).isEqualTo(1); }
            } finally { c.rollback(); }
        }
    }
    @Test void backupDryRollbackAndUpgradePreserveOldRowsAndHistory() throws Exception {
        var target=Nctdt07TestDatabase.Target.valueOf(System.getProperty("hocbong.review.preservation.target","FRESH"));
        var ds=Nctdt07TestDatabase.source(target);var single=new SingleConnectionDataSource(ds.getConnection(),true);
        try {
            var j=new JdbcTemplate(single);
            int version=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
            Path record=Path.of("target/t08-45-"+target.name().toLowerCase(Locale.ROOT)+"-preservation.json");
            String scriptHash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(SCRIPT)));
            Baseline b;
            if(version==96) {
                String dir=j.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
                assertThat(dir).isNotBlank();String file=dir+(dir.endsWith("\\")?"":"\\")+"ctsv_pre_t0845_"+UUID.randomUUID()+".bak";
                j.execute((org.springframework.jdbc.core.ConnectionCallback<Void>)c -> {
                    try(var p=c.prepareStatement("BACKUP DATABASE ["+Nctdt07TestDatabase.name(target)+"] TO DISK=? WITH COPY_ONLY,CHECKSUM")){p.setString(1,file);p.execute();}
                    try(var p=c.prepareStatement("RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){p.setString(1,file);p.execute();}return null;
                });
                long max=j.queryForObject("SELECT MAX(id) FROM dbo.quyen",Long.class),catalog=j.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class);
                b=new Baseline(capture(j,max),history(j),catalog,max,file,scriptHash);JSON.writeValue(record.toFile(),b);
                dry(ds);verify(j,b,false);
            } else {
                assertThat(version).isEqualTo(97);assertThat(record).exists();b=JSON.readValue(record.toFile(),Baseline.class);assertThat(scriptHash).isEqualTo(b.scriptHash());
            }
            var flyway=Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).load();flyway.migrate();flyway.validate();
            verify(j,b,true);
            assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.hb_ket_qua_cuoi WHERE dang_hieu_luc=1",Long.class)).isZero();
            assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.hb_kiem_tra_ket_qua",Long.class)).isZero();
            assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_not_trusted=1 OR is_disabled=1",Integer.class)).isZero();
            assertThat(j.queryForList("SELECT r.ma FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id JOIN dbo.quyen q ON q.id=c.quyen_id WHERE q.ma=N'hocbong.kkht.decision.confirm' AND c.ma_phan_he_ap_dung=N'HOC_BONG'",String.class)).containsExactly("pho_truong_phong");
            System.out.println("T0845 UPGRADE PASS "+target+" V96->97; backup/VERIFYONLY/dryrollback/validate; old projections="+b.projections().size()+"; no account grants or data rewritten");
        } finally { single.destroy(); }
    }
}
