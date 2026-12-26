package pbl6.ctsv.hocbong.kkht.dotxet;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import static org.assertj.core.api.Assertions.*;

/** Existing owner-marked TEST only; no database creation, reset, clean, drop or DEV fallback. */
final class T103TestDatabase implements AutoCloseable {
    private final SimpleDriverDataSource verified;
    SingleConnectionDataSource source;
    private List<String> tables;
    private Map<String,String> baseline;
    private MigrationDataSnapshot preservation;
    private String history;
    private int startingVersion;
    private T103TestDatabase(SimpleDriverDataSource verified){this.verified=verified;}
    static T103TestDatabase open()throws Exception{
        if(!Boolean.getBoolean("hocbong.t103.test.enabled"))throw new IllegalStateException("Explicit T10.3 TEST opt-in required");
        var verified=(SimpleDriverDataSource)Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);
        var state=new T103TestDatabase(verified);
        try{state.prepare(verified);return state;}catch(Exception|AssertionError e){state.close();throw e;}
    }
    private void prepare(SimpleDriverDataSource admin)throws Exception{
        int version;
        // Backup/admin statements do not share migration or rollback-fixture sessions.
        try(var connection=admin.getConnection()){
            var ds=new SingleConnectionDataSource(connection,true);var jdbc=new JdbcTemplate(ds);
            version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
            // V135 adds supplement requests alongside applications/notices/forms to this shared TEST schema; target/owner/marker guards stay unchanged.
            assertThat(version).isBetween(129,135);
            startingVersion=version;
            tables=jdbc.queryForList("""
                SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' OR name IN
                ('yeu_cau_ky','buoc_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem',
                 'hoc_ky','khoa_hoc','don_vi','nganh_quoc_gia','chuong_trinh_dao_tao','sinh_vien','du_lieu_hoc_vu_dong_bo','hoc_phi_sinh_vien_ky','diem_ky_hoc',
                 'nguoi_dung','he_thong_ngoai','hoc_phan') ORDER BY name
                """,String.class);
            preservation=new MigrationDataSnapshot(jdbc,tables);baseline=preservation.fingerprints(jdbc);
            history=SharedMinutesSigningMigrationSqlIT.history(jdbc,startingVersion);
            if(version<135){
                String folder=jdbc.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
                String file=Path.of(folder,"hb-t103-test-v"+version+"-"+UUID.randomUUID()+".bak").toString();
                for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){
                    try(var statement=connection.prepareStatement(sql)){statement.setQueryTimeout(60);statement.setString(1,file);statement.execute();}
                }
                System.out.println("T103_TEST_BACKUP_VERIFIED="+file);
            }
        }
        if(version<135)Flyway.configure().dataSource(verified).cleanDisabled(true).baselineOnMigrate(false).target("135").load().migrate();
        Flyway.configure().dataSource(verified).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        // Sequential rollback fixtures reuse one physical connection; the lock test opens its own second session.
        source=new SingleConnectionDataSource(verified.getConnection(),true);
        var jdbc=new JdbcTemplate(source);assertPreserved(jdbc);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        System.out.println("T103_TEST_READY_VERSION=135 PRESERVED_TABLES="+tables.size());
    }
    private void assertPreserved(JdbcTemplate jdbc)throws Exception{
        assertThat(preservation.fingerprints(jdbc)).isEqualTo(baseline);
        assertThat(SharedMinutesSigningMigrationSqlIT.history(jdbc,startingVersion)).isEqualTo(history);
    }
    Connection independentConnection()throws Exception{return verified.getConnection();}
    void verifyUnchanged()throws Exception{assertPreserved(new JdbcTemplate(source));System.out.println("T103_TEST_POSTFLIGHT_PRESERVED="+tables.size());}
    @Override public void close(){if(source!=null)source.destroy();}
}
