package pbl6.ctsv.foundation.authz;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** Latest schema on the owned targets; persistent historical baselines are never reset or downgraded. */
class AuthzAuxPermissionRetirementIT {
    static final Path SCRIPT=Path.of("src/main/resources/db/migration/V66__authz_remove_unused_aux_permissions.sql");
    static final String RETIRED="N'ctsv.student.read',N'ctsv.foundation.verify'";

    @Test void latestFreshCatalogueContainsNineteenPermissionsAfterRetiringUnusedAuxiliaryCodes() throws Exception {
        var sql = new JdbcTemplate(AuthzTestDatabase.migrateFresh());
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.quyen", Integer.class))
                .as("Latest catalogue retires ctsv.student.read and ctsv.foundation.verify")
                .isEqualTo(19);
        assertThat(count(sql,"vai_tro_tran_quyen")).isEqualTo(22);
        assertThat(count(sql,"vai_tro_quyen")).isEqualTo(22);
        assertThat(sql.queryForList("SELECT ma FROM dbo.quyen WHERE ma IN ("+RETIRED+")",String.class)).isEmpty();
        assertThat(sql.queryForList("SELECT ma FROM dbo.quyen WHERE ma='ctsv.files.uploadEvidence' AND dang_hoat_dong=1",String.class))
                .containsExactly("ctsv.files.uploadEvidence");
        assertGuardsEnabled(sql);
    }

    @ParameterizedTest @ValueSource(strings={"PERMISSION","CEILING"})
    void latestCatalogueStillRejectsOrdinaryDeletesWithOriginalGuardErrors(String target) throws Exception {
        DataSource source=AuthzTestDatabase.migrateFresh();
        var outside=new JdbcTemplate(source);
        var baseline=fullSnapshot(outside);
        try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                if(target.equals("PERMISSION")) {
                    // uploadEvidence has no seeded binding, so its AFTER guard rather than an FK rejects DELETE.
                    assertSqlError(() -> sql.update("DELETE dbo.quyen WHERE ma='ctsv.files.uploadEvidence'"),56065);
                } else {
                    sql.update("""
                        DELETE t FROM dbo.vai_tro_quyen t JOIN dbo.vai_tro r ON r.id=t.vai_tro_id
                        JOIN dbo.quyen p ON p.id=t.quyen_id WHERE r.ma='cv_ctsv' AND p.ma='drl.config.manage'
                        """);
                    assertSqlError(() -> sql.update("""
                        DELETE c FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id
                        JOIN dbo.quyen p ON p.id=c.quyen_id WHERE r.ma='cv_ctsv' AND p.ma='drl.config.manage'
                        """),56066);
                }
            } finally { c.rollback(); }
        }
        assertThat(fullSnapshot(outside)).as("Rejected delete leaves the persistent baseline intact").isEqualTo(baseline);
    }

    @Test void retirementPreservesCustomizedTemplateKillSwitchesAndHistoricalPayloadsAndIncrementsAnyRevisionOnce() throws Exception {
        var source=upgradedSource();
        var outside=new JdbcTemplate(source);
        var baseline=fullSnapshot(outside);
        try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                seedRetiredCatalogue(sql);
                assertThat(sql.update("""
                    DELETE t FROM dbo.vai_tro_quyen t JOIN dbo.vai_tro r ON r.id=t.vai_tro_id
                    JOIN dbo.quyen p ON p.id=t.quyen_id WHERE r.ma='cv_ctsv' AND p.ma='drl.config.manage'
                    """)).isEqualTo(1);
                sql.update("UPDATE dbo.quyen SET dang_hoat_dong=0 WHERE ma='ctsv.sync.manage'");
                sql.update("UPDATE dbo.vai_tro SET dang_hoat_dong=0 WHERE ma='cv_ctsv'");
                sql.update("UPDATE dbo.authz_catalog_meta SET catalog_version=73 WHERE id=1");
                seedHistoricalSnapshots(sql);
                long permissions=count(sql,"quyen"),ceilings=count(sql,"vai_tro_tran_quyen"),templates=count(sql,"vai_tro_quyen");
                var retained=retainedCatalogue(sql);
                var historical=protectedData(sql);
                String guards=guardSnapshot(sql);
                int transactionCount=sql.queryForObject("SELECT @@TRANCOUNT",Integer.class);

                executeMigration(c);

                assertThat(count(sql,"quyen")).isEqualTo(permissions-2);
                assertThat(count(sql,"vai_tro_tran_quyen")).isEqualTo(ceilings-4);
                assertThat(count(sql,"vai_tro_quyen")).isEqualTo(templates-4).isEqualTo(21);
                assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class)).isEqualTo(74);
                assertThat(sql.queryForObject("SELECT @@TRANCOUNT",Integer.class)).as("Migration does not commit its caller's transaction").isEqualTo(transactionCount);
                assertThat(sql.queryForList("SELECT ma FROM dbo.quyen WHERE ma IN ("+RETIRED+")",String.class)).isEmpty();
                assertThat(retainedCatalogue(sql)).as("Every retained row, custom omission and kill-switch is unchanged").isEqualTo(retained);
                assertThat(protectedData(sql)).as("Legacy grants, users, audit and replay receipts keep exact payloads").isEqualTo(historical);
                assertThat(guardSnapshot(sql)).isEqualTo(guards);
                assertGuardsEnabled(sql);
            } finally { c.rollback(); }
        }
        assertThat(fullSnapshot(outside)).as("Successful raw-script probe also rolls back all fixture writes").isEqualTo(baseline);
    }

    @ParameterizedTest @ValueSource(strings={"ctsv.student.read","ctsv.foundation.verify"})
    void existingDenyForEitherRetiredCodeFailsFastWithoutDeletingDataOrDisablingGuards(String code) throws Exception {
        var source=upgradedSource();
        var outside=new JdbcTemplate(source);
        var baseline=fullSnapshot(outside);
        try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                seedRetiredCatalogue(sql);
                long user=sql.queryForObject("SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK,HOLDLOCK) WHERE dia_chi_email=?",Long.class,AuthzUpgradeIT.EMAIL);
                long grant=sql.queryForObject("""
                    SET NOCOUNT ON; INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,hieu_luc_tu,
                      nguoi_cap_quyen_id,thoi_diem_tao,bao_gom_don_vi_con,la_grant_chuan)
                    SELECT ?,id,'DRL','2099-01-01',?,SYSUTCDATETIME(),0,1
                    FROM dbo.vai_tro WHERE ma='cv_ctsv'; SELECT CAST(SCOPE_IDENTITY() AS bigint)
                    """,Long.class,user,user);
                sql.update("""
                    INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id,quyen_id,nguoi_tao_id)
                    SELECT ?,id,? FROM dbo.quyen WHERE ma=?
                    """,grant,user,code);
                var before=fullSnapshot(sql);

                assertSqlError(() -> executeMigration(c),56601);

                int rejectedState=sql.queryForObject("SELECT XACT_STATE()",Integer.class);
                assertThat(rejectedState).as("XACT_ABORT either aborts the batch transaction or leaves it uncommittable").isIn(0,-1);
                if(rejectedState==0) {
                    assertThat(fullSnapshot(sql)).as("An engine rollback restores the entire committed baseline, including DENY and guards").isEqualTo(baseline);
                } else {
                    assertThat(fullSnapshot(sql)).as("Before caller rollback, the rejected DENY fixture remains completely unchanged").isEqualTo(before);
                    assertThat(sql.queryForList("""
                        SELECT p.ma FROM dbo.phan_quyen_nguoi_dung_tu_choi d JOIN dbo.quyen p ON p.id=d.quyen_id WHERE d.grant_id=?
                        """,String.class,grant)).containsExactly(code);
                }
                assertGuardsEnabled(sql);
            } finally { c.rollback(); } // XACT_ABORT can doom this transaction; never depend on a savepoint.
        }
        assertThat(fullSnapshot(outside)).as("DENY probe leaves no persistent user/grant/audit/receipt/catalogue writes").isEqualTo(baseline);
    }

    @Test void failureAfterCatalogueDeletesRollsBackAllDataAndRestoresOriginalGuards() throws Exception {
        var source=upgradedSource();
        var outside=new JdbcTemplate(source);
        var baseline=fullSnapshot(outside);
        try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                seedRetiredCatalogue(sql);
                sql.update("UPDATE dbo.authz_catalog_meta SET catalog_version=73 WHERE id=1");
                sql.execute("ALTER TABLE dbo.authz_catalog_meta ADD CONSTRAINT SYNTHETIC_CK_AUTHZ66_REVISION CHECK(catalog_version=73)");
                // The real script deletes rows and disables both guards before attempting the rejected revision update.
                assertSqlError(() -> executeMigration(c),547);
                int rejectedState=sql.queryForObject("SELECT XACT_STATE()",Integer.class);
                assertThat(rejectedState).as("Late failure cannot leave a committable partial migration").isIn(0,-1);
                if(rejectedState==0)
                    assertThat(fullSnapshot(sql)).as("An engine rollback already restores the complete committed baseline").isEqualTo(baseline);
            } finally { c.rollback(); }
        }
        assertThat(fullSnapshot(outside)).as("Outer rollback restores data and transactional trigger DDL after a late error").isEqualTo(baseline);
        assertThat(outside.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE name='SYNTHETIC_CK_AUTHZ66_REVISION'",Integer.class)).isZero();
        assertGuardsEnabled(outside);
    }

    @Test void autocommitInvocationWithAlreadyRetiredCatalogueRollsBackItsOwnedTransactionWithoutChanges() throws Exception {
        var source=AuthzTestDatabase.migrateFresh();
        var outside=new JdbcTemplate(source);
        var baseline=fullSnapshot(outside);
        try(var c=source.getConnection()) {
            assertThat(c.getAutoCommit()).isTrue();
            var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            assertThat(sql.queryForObject("SELECT @@TRANCOUNT",Integer.class)).isZero();

            assertSqlError(() -> executeMigration(c),56602);

            assertThat(sql.queryForObject("SELECT XACT_STATE()",Integer.class)).isZero();
            assertThat(sql.queryForObject("SELECT @@TRANCOUNT",Integer.class)).isZero();
        }
        assertThat(fullSnapshot(outside)).as("The script's own transaction fails safely without committing any fixture or catalogue changes").isEqualTo(baseline);
        assertGuardsEnabled(outside);
    }

    @Test void appliedLatestUpgradeCannotBeTargetedBackToAHistoricalMilestone() throws Exception {
        var sql=new JdbcTemplate(upgradedSource());
        String before=json(sql,"SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank");
        assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade("61"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("below the applied AUTHZ database version 66");
        assertThat(json(sql,"SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank")).isEqualTo(before);
    }

    static DataSource upgradedSource() throws Exception {
        new AuthzUpgradeIT().genuineUpgradeOrVerifyRecordedRun();
        return AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
    }

    /** Reconstruct only the pre-retirement delta inside the caller's rollback transaction, never Flyway history. */
    static void seedRetiredCatalogue(JdbcTemplate sql) {
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.quyen WHERE ma IN ("+RETIRED+")",Integer.class)).isZero();
        sql.update("""
            INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
            VALUES ('ctsv.student.read','CTSV',1,0,1),('ctsv.foundation.verify','CTSV',1,0,1)
            """);
        assertThat(sql.update("""
            INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc,mac_dinh_chan)
            SELECT r.id,p.id,CASE WHEN r.ma='admin_ctsv' THEN 'CTSV' ELSE 'DRL' END,'TOAN_TRUONG',0,0
            FROM dbo.vai_tro r CROSS JOIN dbo.quyen p WHERE r.ma IN ('admin_ctsv','cv_ctsv')
              AND p.ma IN ('ctsv.student.read','ctsv.foundation.verify')
            """)).isEqualTo(4);
        assertThat(sql.update("""
            INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
            SELECT c.vai_tro_id,c.quyen_id,c.ma_phan_he_ap_dung,c.pham_vi_yeu_cau
            FROM dbo.vai_tro_tran_quyen c JOIN dbo.quyen p ON p.id=c.quyen_id
            WHERE p.ma IN ('ctsv.student.read','ctsv.foundation.verify')
            """)).isEqualTo(4);
    }

    static void seedHistoricalSnapshots(JdbcTemplate sql) {
        long user=sql.queryForObject("SELECT id FROM dbo.nguoi_dung WHERE dia_chi_email=?",Long.class,AuthzUpgradeIT.EMAIL);
        String payload="{\"permissionCodes\":[\"ctsv.student.read\",\"ctsv.foundation.verify\",\"ctsv.files.uploadEvidence\"]}";
        UUID correlation=UUID.randomUUID();
        sql.update("""
            INSERT dbo.nhat_ky_phan_quyen(actor_user_id,target_type,target_id,action,after_snapshot,reason,correlation_id)
            VALUES (?,'CATALOG','1','UPDATE',?,'SYNTHETIC historical catalogue payload',?)
            """,user,payload,correlation);
        sql.update("""
            INSERT dbo.authz_idempotency_receipt(actor_user_id,http_method,path_template,idempotency_key,payload_hash,status,response_status,response_body,created_at,expires_at)
            VALUES (?,'POST','/cap-quyen',?,'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb','COMPLETED',201,?,'2099-01-01','2099-01-02')
            """,user,correlation,payload);
    }

    static void executeMigration(Connection c) throws Exception {
        try(var statement=c.createStatement()) {
            boolean result=statement.execute(Files.readString(SCRIPT));
            while(true) {
                if(result) { try(var rows=statement.getResultSet()) { while(rows.next()) { /* Drain every result so later SQL errors surface. */ } } }
                else if(statement.getUpdateCount()==-1) break;
                result=statement.getMoreResults();
            }
        }
    }

    static void assertSqlError(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,int expected) {
        assertThatThrownBy(action).satisfies(failure -> {
            Throwable root=failure;
            while(root.getCause()!=null) root=root.getCause();
            assertThat(root).isInstanceOf(SQLException.class);
            assertThat(((SQLException)root).getErrorCode()).isEqualTo(expected);
        });
    }

    static void assertGuardsEnabled(JdbcTemplate sql) {
        assertThat(sql.queryForList("""
            SELECT name FROM sys.triggers WHERE name IN ('TR_quyen_authz_guard','TR_vttq_authz_guard')
              AND is_disabled=0 ORDER BY name
            """,String.class)).containsExactly("TR_quyen_authz_guard","TR_vttq_authz_guard");
    }

    static String guardSnapshot(JdbcTemplate sql) {
        return json(sql,"SELECT name,is_disabled,OBJECT_DEFINITION(object_id) definition FROM sys.triggers WHERE name IN ('TR_quyen_authz_guard','TR_vttq_authz_guard') ORDER BY name");
    }

    static Map<String,String> retainedCatalogue(JdbcTemplate sql) {
        var rows=new LinkedHashMap<String,String>();
        rows.put("permissions",json(sql,"SELECT * FROM dbo.quyen WHERE ma NOT IN ("+RETIRED+") ORDER BY id"));
        rows.put("ceilings",json(sql,"SELECT c.* FROM dbo.vai_tro_tran_quyen c JOIN dbo.quyen p ON p.id=c.quyen_id WHERE p.ma NOT IN ("+RETIRED+") ORDER BY c.vai_tro_id,c.quyen_id,c.ma_phan_he_ap_dung"));
        rows.put("templates",json(sql,"SELECT t.* FROM dbo.vai_tro_quyen t JOIN dbo.quyen p ON p.id=t.quyen_id WHERE p.ma NOT IN ("+RETIRED+") ORDER BY t.vai_tro_id,t.quyen_id,t.ma_phan_he_ap_dung,t.pham_vi_yeu_cau"));
        return rows;
    }

    static Map<String,String> protectedData(JdbcTemplate sql) {
        var rows=new LinkedHashMap<String,String>();
        for(String table:new String[]{"nguoi_dung","can_bo","sinh_vien","vai_tro","phan_quyen_nguoi_dung","nhat_ky_phan_quyen","authz_idempotency_receipt","hb_nhat_ky","VaiTro","ChucNang","NhatKyAuth","LienKetHoSo"})
            rows.put(table,json(sql,"SELECT * FROM dbo."+table+" ORDER BY id"));
        rows.put("denies",json(sql,"SELECT * FROM dbo.phan_quyen_nguoi_dung_tu_choi ORDER BY grant_id,quyen_id"));
        rows.put("authRoleBindings",json(sql,"SELECT * FROM dbo.TaiKhoan_VaiTro ORDER BY TaiKhoanID,VaiTroID"));
        rows.put("authPermissionBindings",json(sql,"SELECT * FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID"));
        return rows;
    }

    static Map<String,String> fullSnapshot(JdbcTemplate sql) {
        var rows=new LinkedHashMap<>(protectedData(sql));
        rows.put("permissions",json(sql,"SELECT * FROM dbo.quyen ORDER BY id"));
        rows.put("ceilings",json(sql,"SELECT * FROM dbo.vai_tro_tran_quyen ORDER BY vai_tro_id,quyen_id,ma_phan_he_ap_dung"));
        rows.put("templates",json(sql,"SELECT * FROM dbo.vai_tro_quyen ORDER BY vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau"));
        rows.put("meta",json(sql,"SELECT * FROM dbo.authz_catalog_meta ORDER BY id"));
        rows.put("guards",guardSnapshot(sql));
        return rows;
    }

    static long count(JdbcTemplate sql,String table) { return sql.queryForObject("SELECT COUNT(*) FROM dbo."+table,Long.class); }
    static String json(JdbcTemplate sql,String query) { return String.join("",sql.queryForList(query+" FOR JSON PATH,INCLUDE_NULL_VALUES",String.class)); }
}
