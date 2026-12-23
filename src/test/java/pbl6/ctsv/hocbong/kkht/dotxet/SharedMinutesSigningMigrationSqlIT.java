package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Authorized, owner-marked UPGRADE TEST only. Synthetic legacy states and DDL roll back before the real upgrade. */
class SharedMinutesSigningMigrationSqlIT {
    @Test void upgrade128PreservesHistoryAndEveryLegacyStateWithoutNewTables()throws Exception {
        if(!Boolean.getBoolean("hocbong.minutes.signing.test.enabled"))throw new IllegalStateException("Explicit signing TEST opt-in required");
        var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var jdbc=new JdbcTemplate(ds);
        int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
        assertThat(version).isIn(121,126,128);
        var protectedTables=jdbc.queryForList("SELECT name FROM sys.tables WHERE (name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%') AND name NOT IN('hb_ky_bien_ban','hb_buoc_ky_bien_ban') ORDER BY name",String.class);
        var before=Nctdt08MigrationSqlIT.fingerprints(jdbc,protectedTables);String history=history(jdbc,121);
        String backup=null;
        if(version<128) {
            backup=Nctdt07UpgradeSqlIT.backup(ds);
            new ObjectMapper().writeValue(Path.of("target/hb-shared-signing-v128-preservation.json").toFile(),Map.of("backup",backup,"rows",before,"history121",history));
            if(version<126)Flyway.configure().dataSource(ds).cleanDisabled(true).target("126").load().migrate();
            var commonBefore=common(jdbc);
            legacyDryRuns(ds);
            assertThat(common(jdbc)).isEqualTo(commonBefore);
            if(!Boolean.getBoolean("hocbong.shared.signing.apply")) {
                System.out.println("HB_SHARED_SIGNING_V128_DRY_RUN: all eight legacy states passed; original shared rows restored; V128 not applied.");return;
            }
            Flyway.configure().dataSource(ds).cleanDisabled(true).target("128").load().migrate();
            assertThat(common(jdbc)).isEqualTo(commonBefore);
        }
        Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
        assertThat(history(jdbc,121)).isEqualTo(history);
        assertThat(Nctdt08MigrationSqlIT.fingerprints(jdbc,protectedTables)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT OBJECT_ID('dbo.hb_ky_bien_ban','U')",Long.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT OBJECT_ID('dbo.hb_buoc_ky_bien_ban','U')",Long.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='127'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        System.out.println("HB_SHARED_SIGNING_V128: upgrade and eight legacy states (transactional rollback); preserved "+protectedTables.size()+" HB tables, common signing rows and Flyway <=121; V127 reserved. Backup="+backup);
    }
    static String history(JdbcTemplate j,int max){return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=? ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class,max);}
    static Map<String,String> common(JdbcTemplate j)throws Exception {
        // New nullable metadata columns are compared separately by the legacy tests; protect original values here.
        var result=new TreeMap<String,String>();
        for(String table:List.of("yeu_cau_ky","buoc_ky","lan_goi_dich_vu_ky","bien_nhan_ky","tep_ket_qua_ky","lan_kiem_tra_chung_thu")) {
            var cols=j.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) AND name NOT IN('ma_lenh_noi_bo','nguoi_thao_tac_noi_bo_id','vai_tro_noi_bo_id','vung_ky_goc_json','du_lieu_bien_nhan_json') ORDER BY column_id",String.class,"dbo."+table);
            String own=table.equals("yeu_cau_ky")?"t.id":table.equals("buoc_ky")?"t.yeu_cau_ky_id":table.equals("lan_kiem_tra_chung_thu")?"(SELECT b.yeu_cau_ky_id FROM dbo.buoc_ky b WHERE b.id=t.buoc_ky_id)":"t.yeu_cau_ky_id";
            String rows=j.queryForObject("SELECT (SELECT "+String.join(",",cols.stream().map(c->"t.["+c+"]").toList())+" FROM dbo."+table+" t WHERE NOT EXISTS(SELECT 1 FROM dbo.yeu_cau_ky q WHERE q.id="+own+" AND q.phien_ban_adapter='ctsv-hocbong-minutes-v1') ORDER BY t.id FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);
            result.put(table,rows);
        }return result;
    }
    static void legacyDryRuns(DataSource target)throws Exception {
        var j=new JdbcTemplate(target);
        var source=j.queryForMap("""
            SELECT TOP(1) r.id review,r.nguoi_gui_id actor,p.tep_goc_id fileId,t.sha256
            FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_van_ban_id
            JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he=N'HOC_BONG'
            JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id JOIN dbo.nguoi_dung u ON u.id=r.nguoi_gui_id
            WHERE r.trang_thai='confirmed' AND u.dia_chi_email LIKE 'SYN-%@example.invalid'
              AND NOT EXISTS(SELECT 1 FROM dbo.hb_ky_bien_ban q WHERE q.kiem_tra_id=r.id)
              AND NOT EXISTS(SELECT 1 FROM dbo.yeu_cau_ky q WHERE q.phien_ban_van_ban_id=p.id)
            ORDER BY r.id
            """);
        long review=((Number)source.get("review")).longValue(),actor=((Number)source.get("actor")).longValue(),file=((Number)source.get("fileId")).longValue();
        long role=j.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma='cv_ctsv'",Long.class);
        var transactions=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(target));
        for(String phase:List.of("waiting","queued","upload_intent","uploaded","sign_intent","receipt","completed","unknown")) {
            System.out.println("HB_V128_DRY_PHASE="+phase);
            transactions.executeWithoutResult(status->{
                status.setRollbackOnly();
                    UUID key=UUID.randomUUID(),operation=UUID.randomUUID(),signKey=UUID.randomUUID(),cert=UUID.randomUUID(),document=UUID.randomUUID(),receiptId=UUID.randomUUID();
                    String hash=(String)source.get("sha256"),serial="SYN-"+"s".repeat(300);
                    long request=j.queryForObject("DECLARE @ids TABLE(id bigint);INSERT dbo.hb_ky_bien_ban(kiem_tra_id,category_id,che_do,nguoi_tao_id,ma_lenh_tao,tao_luc,cap_nhat_luc) OUTPUT inserted.id INTO @ids VALUES(?,?,'TEST',?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET());SELECT id FROM @ids",Long.class,review,UUID.randomUUID(),actor,key);
                    String receipt=null;Instant signedAt=Instant.parse("2026-12-23T00:00:00.123456749Z");
                    if(Set.of("receipt","completed").contains(phase)) {
                        var body=new pbl6.ctsv.shared.ca.CaProviderDtos.Receipt(receiptId,document,cert,serial,"officer.e@dut.udn.vn","SYN Signer",hash,hash,signedAt,"valid");
                        try {receipt=new ObjectMapper().findAndRegisterModules().writeValueAsString(body);}catch(Exception e){throw new AssertionError(e);}
                    }
                    String geometry="{\"page\":1,\"x\":1.2345678901234E-4,\"y\":60.0,\"width\":150.0,\"height\":50.0}";
                    for(int order=1;order<=3;order++) {
                        boolean accepted=order==1&&!phase.equals("waiting");String state=order==1?phase:"waiting";
                        j.update("""
                            INSERT dbo.hb_buoc_ky_bien_ban(yeu_cau_id,thu_tu,vai_tro,email_ca,trang_thai,nguoi_ky_id,vai_tro_id,account_issuer,account_id,token_version,ma_lenh_ky,bam_lenh_ky,operation_id,vung_ky_json,tep_dau_vao_id,bam_dau_vao,
                              chung_thu_id,ca_user_id,serial_ca,ten_ca,document_ca_id,receipt_ca_id,bien_nhan_json,tep_dau_ra_id,bam_dau_ra,ky_luc,ma_loi,lease_id,lease_den,tao_luc,cap_nhat_luc)
                            VALUES(?,?,?,?,?,?,?,?,?,?,?,CONVERT(binary(32),?),?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
                            """,request,order,pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanPolicy.role(order),pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanPolicy.email(order),state,
                            accepted?actor:null,accepted?role:null,accepted?"SYN-V128":null,accepted?UUID.randomUUID():null,accepted?1L:null,accepted?signKey:null,accepted?new byte[32]:null,accepted?operation:null,accepted?geometry:null,accepted?file:null,accepted?hash:null,
                            accepted?cert:null,accepted?cert:null,accepted?serial:null,accepted?"SYN Signer":null,accepted?document:null,receipt==null||order!=1?null:receiptId,order==1?receipt:null,order==1&&phase.equals("completed")?file:null,order==1&&phase.equals("completed")?hash:null,order==1&&phase.equals("completed")?signedAt.atOffset(java.time.ZoneOffset.UTC):null,
                            order==1&&phase.equals("unknown")?"SIGNING_RESULT_UNKNOWN":null,accepted?UUID.randomUUID():null,accepted?java.time.OffsetDateTime.now().minusMinutes(1):null);
                    }
                    try {executeMigration(j);}catch(Exception e){throw new AssertionError("V128 legacy phase "+phase,e);}
                    assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky WHERE ma_lenh_noi_bo=?",Integer.class,key)).isEqualTo(1);
                    if(!phase.equals("waiting")) {
                        var row=j.queryForMap("SELECT giai_doan_xu_ly,vung_ky_goc_json,ma_lien_ket_yeu_cau FROM dbo.lan_goi_dich_vu_ky WHERE ma_lenh_noi_bo=?",signKey);
                        assertThat(row.get("giai_doan_xu_ly")).isEqualTo(phase);assertThat(row.get("vung_ky_goc_json")).isEqualTo(geometry);assertThat(row.get("ma_lien_ket_yeu_cau").toString()).isEqualToIgnoringCase(operation.toString());
                    }
                    if(receipt!=null)assertThat(j.queryForObject("SELECT du_lieu_bien_nhan_json FROM dbo.bien_nhan_ky WHERE chu_ky_ben_ngoai_id=?",String.class,receiptId)).isEqualTo(receipt);
            });
        }
    }
    static void executeMigration(JdbcTemplate j)throws Exception {
        String text;
        try(var in=SharedMinutesSigningMigrationSqlIT.class.getResourceAsStream("/db/migration/V128__hoc_bong_shared_signing_ledger.sql")){text=new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8);}
        for(String batch:text.split("(?im)^GO\\s*$"))if(!batch.isBlank())j.execute(batch);
    }
}
