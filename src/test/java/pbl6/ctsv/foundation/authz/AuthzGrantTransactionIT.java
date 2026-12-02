package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** SQL provisioning-mechanism fixture, not the AUTHZ-05 API implementation. All transactions roll back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzGrantTransactionIT {
    DataSource source;
    List<Long> baselineAuditIds;
    @BeforeAll void guardedUpgradeTarget() throws Exception {
        new AuthzUpgradeIT().genuineUpgradeOrVerifyRecordedRun();
        source=AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
        var sql=new JdbcTemplate(source);
        assertThat(sql.queryForObject("SELECT MAX(CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(66);
        AuthzRetainedAuditBaseline.assertOnlyRetainedAuthz05Audit(sql);
        baselineAuditIds=sql.queryForList("SELECT id FROM dbo.nhat_ky_phan_quyen ORDER BY id",Long.class);
    }

    @ParameterizedTest @ValueSource(strings={"OMITTED","NULL","EMPTY","EXPLICIT_DENY"})
    void grantDenyVersionAuditReceiptAreAtomicForDefaultAndExplicitSelection(String selection) throws Exception {
        var outside=new JdbcTemplate(source);
        long initialGrants=count(outside,"phan_quyen_nguoi_dung"),initialAudit=count(outside,"nhat_ky_phan_quyen");
        try (var c=source.getConnection()) {
            c.setAutoCommit(false); var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                long user=lockUser(sql);
                long version=sql.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user);
                UUID key=UUID.randomUUID();
                long id=createOrReplay(sql,user,key,selection,null);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id=?",Integer.class,id)).isEqualTo(selection.equals("EMPTY")?0:1);
                assertThat(sql.queryForList("SELECT p.ma FROM dbo.phan_quyen_nguoi_dung_tu_choi d JOIN dbo.quyen p ON p.id=d.quyen_id WHERE d.grant_id=?",String.class,id))
                        .containsExactlyElementsOf(selection.equals("EMPTY")?List.of():List.of("drl.signing.reconcile"));
                assertThat(sql.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user)).isEqualTo(version+1);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE correlation_id=? AND target_id=?",Integer.class,key,Long.toString(id))).isEqualTo(1);
                String snapshot=sql.queryForObject("SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id=?",String.class,key);
                assertThat(new ObjectMapper().readTree(snapshot).path("selection").asText()).isEqualTo(selection);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=? AND status='COMPLETED'",Integer.class,key)).isEqualTo(1);
            } finally { c.rollback(); }
        }
        assertThat(count(outside,"phan_quyen_nguoi_dung")).isEqualTo(initialGrants);
        assertThat(count(outside,"nhat_ky_phan_quyen")).isEqualTo(initialAudit);
        assertNoTemporaryWrites(outside);
    }

    @ParameterizedTest @ValueSource(strings={"GRANT","DENY","VERSION","AUDIT","RECEIPT","INVALID_AUDIT"})
    void failureAtEachStepRollsBackGrantDenyVersionAuditAndReceipt(String stage) throws Exception {
        var outside=new JdbcTemplate(source);
        long grants=count(outside,"phan_quyen_nguoi_dung");
        long user=outside.queryForObject("SELECT id FROM dbo.nguoi_dung WHERE dia_chi_email=?",Long.class,AuthzUpgradeIT.EMAIL);
        long version=outside.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user);
        try (var c=source.getConnection()) {
            c.setAutoCommit(false); var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                lockUser(sql);
                assertThatThrownBy(() -> createOrReplay(sql,user,UUID.randomUUID(),"OMITTED",stage))
                        .isInstanceOf(stage.equals("INVALID_AUDIT")?org.springframework.dao.DataAccessException.class:IllegalStateException.class);
            } finally { c.rollback(); }
        }
        assertThat(count(outside,"phan_quyen_nguoi_dung")).isEqualTo(grants);
        assertThat(outside.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user)).isEqualTo(version);
        assertNoTemporaryWrites(outside);
    }

    @Test void replayPreservesExplicitlyAuditedReconcileInsteadOfReapplyingDefaultDeny() throws Exception {
        try (var c=source.getConnection()) {
            c.setAutoCommit(false); var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                long user=lockUser(sql); UUID key=UUID.randomUUID();
                long id=createOrReplay(sql,user,key,"EMPTY",null);
                long version=sql.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user);
                String audit=sql.queryForObject("SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id=?",String.class,key);
                // Repeated provisioning discovers the committed intent before applying defaults.
                assertThat(createOrReplay(sql,user,key,"OMITTED",null)).isEqualTo(id);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id=?",Integer.class,id)).isZero();
                assertThat(sql.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id=?",Long.class,user)).isEqualTo(version);
                assertThat(sql.queryForList("SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id=?",String.class,key)).containsExactly(audit);
                assertThat(new ObjectMapper().readTree(audit).path("explicitReconcile").asBoolean()).isTrue();
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",Integer.class,key)).isEqualTo(1);
            } finally { c.rollback(); }
        }
        assertNoTemporaryWrites(new JdbcTemplate(source));
    }

    long createOrReplay(JdbcTemplate sql,long user,UUID key,String selection,String fault) throws Exception {
        var recorded=sql.queryForList("SELECT target_id FROM dbo.nhat_ky_phan_quyen WHERE correlation_id=? AND action='CREATE' AND target_type='GRANT'",String.class,key);
        if (!recorded.isEmpty()) {
            assertThat(recorded).hasSize(1);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE actor_user_id=? AND idempotency_key=? AND status='COMPLETED'",Integer.class,user,key)).isEqualTo(1);
            return Long.parseLong(recorded.getFirst());
        }
        long id=sql.queryForObject("""
            SET NOCOUNT ON; INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,hieu_luc_tu,
              nguoi_cap_quyen_id,thoi_diem_tao,bao_gom_don_vi_con,la_grant_chuan)
            SELECT ?,id,'DRL','2099-01-01',?,SYSUTCDATETIME(),0,1 FROM dbo.vai_tro WHERE ma='cv_ctsv';
            SELECT CAST(SCOPE_IDENTITY() AS bigint)
            """,Long.class,user,user);
        failAt("GRANT",fault);
        List<Long> denied=selection.equals("EMPTY")?List.of():sql.queryForList("""
            SELECT c.quyen_id FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id
            JOIN dbo.quyen p ON p.id=c.quyen_id WHERE r.ma='cv_ctsv' AND c.ma_phan_he_ap_dung='DRL'
              AND ((? IN ('OMITTED','NULL') AND c.mac_dinh_chan=1) OR (?='EXPLICIT_DENY' AND p.ma='drl.signing.reconcile'))
            """,Long.class,selection,selection);
        for (long permission:denied) sql.update("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id,quyen_id,nguoi_tao_id) VALUES (?,?,?)",id,permission,user);
        failAt("DENY",fault);
        sql.update("UPDATE dbo.nguoi_dung SET authz_version=authz_version+1 WHERE id=?",user); failAt("VERSION",fault);
        String snapshot=new ObjectMapper().writeValueAsString(Map.of("grantId",Long.toString(id),"selection",selection,"explicitReconcile",selection.equals("EMPTY"),"deniedPermissionIds",denied));
        sql.update("INSERT dbo.nhat_ky_phan_quyen(actor_user_id,target_type,target_id,action,after_snapshot,reason,correlation_id) VALUES (?,'GRANT',?,'CREATE',?,?,?)",
                user,Long.toString(id),snapshot,"INVALID_AUDIT".equals(fault)?null:"SYNTHETIC authorized provisioning fixture",key);
        failAt("AUDIT",fault);
        sql.update("""
            INSERT dbo.authz_idempotency_receipt(actor_user_id,http_method,path_template,idempotency_key,payload_hash,status,response_status,response_body,created_at,expires_at)
            VALUES (?,'POST','/cap-quyen',?,'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa','COMPLETED',201,?, '2099-01-01','2099-01-02')
            """,user,key,snapshot); failAt("RECEIPT",fault);
        return id;
    }

    long lockUser(JdbcTemplate sql) { return sql.queryForObject("SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK,HOLDLOCK) WHERE dia_chi_email=?",Long.class,AuthzUpgradeIT.EMAIL); }
    long count(JdbcTemplate sql,String table) { return sql.queryForObject("SELECT COUNT(*) FROM dbo."+table,Long.class); }
    void failAt(String stage,String fault) { if(stage.equals(fault)) throw new IllegalStateException("Synthetic fault after "+stage); }
    void assertNoTemporaryWrites(JdbcTemplate sql) {
        assertThat(count(sql,"phan_quyen_nguoi_dung_tu_choi")).isZero();
        AuthzRetainedAuditBaseline.assertOnlyRetainedAuthz05Audit(sql);
        assertThat(sql.queryForList("SELECT id FROM dbo.nhat_ky_phan_quyen ORDER BY id",Long.class))
            .containsExactlyElementsOf(baselineAuditIds);
        assertThat(count(sql,"authz_idempotency_receipt")).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan=1",Long.class)).isZero();
    }
}
