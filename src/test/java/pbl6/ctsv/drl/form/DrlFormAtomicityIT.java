package pbl6.ctsv.drl.form;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.form.DrlFormReader;
import pbl6.ctsv.drl.form.DrlFormService;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.web.DrlFormController;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.createPayload;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.newCode;

@Tag("drl-sql")
class DrlFormAtomicityIT {
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager transactions;

    @BeforeAll
    static void migrateGuardedDatabase() throws SQLException {
        var source = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        transactions = new JdbcTransactionManager(source);
    }

    @ParameterizedTest(name = "failure writing {0} rolls back the full command")
    @ValueSource(strings = {"nhat_ky_thao_tac", "RLBieuMauBienNhan"})
    void aRealInsertDenialMarksTheWholeCommandForRollback(String deniedTable) {
        String code = newCode();
        UUID key = UUID.randomUUID();
        byte[] body = createPayload(code).getBytes(StandardCharsets.UTF_8);
        long actor = new TransactionTemplate(transactions).execute(status -> {
            long userId = createActor();
            var service = serviceFor(authzFor(userId));
            jdbc.execute("CREATE USER drl_form_failure_it WITHOUT LOGIN");
            jdbc.execute("ALTER ROLE drl_form_runtime ADD MEMBER drl_form_failure_it");
            jdbc.execute("GRANT INSERT ON dbo.nhat_ky_thao_tac TO drl_form_failure_it");
            jdbc.execute("GRANT INSERT ON dbo.chi_tiet_nhat_ky_thao_tac TO drl_form_failure_it");
            jdbc.execute("DENY INSERT ON dbo." + deniedTable + " TO drl_form_failure_it");
            jdbc.execute("EXECUTE AS USER=N'drl_form_failure_it'");
            try {
                var failure = assertThrows(DrlProblem.class, () -> service.save(userId, null, key, body));
                assertThat(NestedExceptionUtils.getMostSpecificCause(failure))
                        .isInstanceOfSatisfying(SQLException.class, sql -> assertThat(sql.getErrorCode()).isEqualTo(229));
                assertThat(status.isRollbackOnly()).as("service must mark its participating transaction").isTrue();
            } finally {
                jdbc.execute("REVERT");
            }

            // Observe the earlier writes before the outer fixture transaction completes the rollback.
            assertThat(jdbc.queryForObject("SELECT DaNiemPhong FROM dbo.RLBieuMau WHERE MaBieuMau=?",
                    Boolean.class, code)).isTrue();
            assertThat(auditRows(userId)).isEqualTo(deniedTable.equals("RLBieuMauBienNhan") ? 1 : 0);
            assertThat(receipts(userId)).isZero();
            status.setRollbackOnly();
            return userId;
        });
        assertRolledBack(code, actor);
        assertThat(jdbc.queryForObject("SELECT USER_ID(N'drl_form_failure_it')", Integer.class)).isNull();
    }

    @Test
    @Timeout(30)
    void concurrentPostReturnsInProgressBeforeTheFirstTransactionFinishes() throws Exception {
        String code = newCode();
        UUID key = UUID.randomUUID();
        byte[] body = createPayload(code).getBytes(StandardCharsets.UTF_8);
        long actor;
        try (var worker = Executors.newSingleThreadExecutor()) {
            var holder = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                actor = createActor();
                var port = authzFor(actor);
                var service = serviceFor(port);
                var mvc = MockMvcBuilders.standaloneSetup(new DrlFormController(service, port))
                        .setControllerAdvice(new DrlProblemAdvice()).build();
                assertThat(service.save(actor, null, key, body).replayed()).isFalse();
                var contender = worker.submit(() -> mvc.perform(post("/api/ctsv/drl/quan-ly/bieu-mau")
                                .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(actor, null, null))
                                .contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", key).content(body))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_IN_PROGRESS")));
                contender.get(5, TimeUnit.SECONDS);
                assertThat(auditRows(actor)).isOne();
                assertThat(receipts(actor)).isOne();
            } finally {
                transactions.rollback(holder);
            }
        }
        assertRolledBack(code, actor);
    }

    private static FoundationAuthzPort authzFor(long actor) {
        var port = mock(FoundationAuthzPort.class);
        when(port.checkManagement(actor, SubsystemCode.DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        return port;
    }

    private static DrlFormService serviceFor(FoundationAuthzPort port) {
        return new DrlFormService(port, jdbc, transactions, new DrlFormReader(jdbc));
    }

    private static long createActor() {
        return insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL102 atomicity test')");
    }

    private static int auditRows(long actor) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?", Integer.class, actor);
    }

    private static int receipts(long actor) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?", Integer.class, actor);
    }

    private static void assertRolledBack(String code, long actor) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE MaBieuMau=?", Integer.class, code)).isZero();
        assertThat(auditRows(actor)).isZero();
        assertThat(receipts(actor)).isZero();
    }
}
