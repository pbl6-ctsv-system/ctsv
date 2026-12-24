package pbl6.ctsv.drl.personal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** Real SQL Server/TX/scoring/audit. Only public Foundation ports are mocked, with synthetic identities. */
@Tag("drl-sql")
class DrlPersonalSqlIT {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static DataSource database;
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager transactions;
    private FoundationAuthzPort access;
    private StudentReferenceSource students;
    private DrlPersonalService service;

    private record Fixture(long actor, long student, long otherStudent, long form, long round,
                           long facultyRound, long classRound, long ballot, long otherBallot,
                           long firstCriterion, long secondCriterion, long guidance) {
        UserIdentity identity() {
            return new UserIdentity(actor, student, null);
        }

        List<CellInput> scores(String first, String second) {
            return List.of(new CellInput(Long.toString(firstCriterion), first),
                    new CellInput(Long.toString(secondCriterion), second));
        }
    }

    @BeforeAll
    static void start() throws Exception {
        database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        transactions = new JdbcTransactionManager(database);
    }

    @BeforeEach
    void configurePorts() {
        access = mock(FoundationAuthzPort.class);
        students = mock(StudentReferenceSource.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        when(students.studentIdentities(anySet())).thenReturn(Map.of());
        when(students.classIdentities(anySet())).thenReturn(Map.of());
        when(students.semesterIdentities(anySet())).thenReturn(Map.of());
        service = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc),
                transactions, access, students);
    }

    @Test
    void aSavedBlankDraftIsDistinctFromAnUntouchedBallotAndPreservesNullScores() {
        Fixture f = fixture();
        JsonNode untouched = detail(f);
        assertThat(untouched.path("draftState").asText()).isEqualTo("NOT_SAVED");
        assertThat(untouched.path("draftTotal").isNull()).isTrue();
        assertThat(untouched.path("scores")).hasSize(2);

        service.write(f.identity(), f.ballot(), false, () -> f.scores(null, null));

        JsonNode saved = detail(f);
        assertThat(saved.path("draftState").asText()).isEqualTo("SAVED");
        assertThat(saved.path("draftTotal").asText()).isEqualTo("0.0");
        assertThat(saved.path("selfTotal").isNull()).isTrue();
        assertThat(saved.path("selfConfirmed").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=? AND DiemCN IS NULL AND DiemLop IS NULL",
                Integer.class, f.ballot())).isEqualTo(2);
        assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED");
        JsonNode listed = tree(service.list(f.identity(), "ACTIVE", 0, 20)).path("items").get(0);
        assertThat(listed.path("selfTotal").isNull()).isTrue();
    }

    @Test
    void confirmationWithoutSavingNormalizesScoresAndWritesFlagTimeAndAuditTogether() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), true, () -> f.scores("2.35", null));

        JsonNode confirmed = detail(f);
        assertThat(confirmed.path("draftState").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmed.path("selfConfirmed").asBoolean()).isTrue();
        assertThat(confirmed.path("selfConfirmedAt").isTextual()).isTrue();
        assertThat(confirmed.path("selfTotal").asText()).isEqualTo("2.4");
        assertThat(confirmed.path("draftTotal").asText()).isEqualTo("2.4");
        assertThat(stored(f, "DiemCN")).containsExactly("2.4", "0.0");
        assertThat(stored(f, "DiemLop")).containsExactly(null, null);
        assertThat(audit(f)).containsExactly("DRL_SELF_CONFIRMED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.chi_tiet_nhat_ky_thao_tac d JOIN dbo.nhat_ky_thao_tac a ON a.id=d.nhat_ky_id
                WHERE a.loai_doi_tuong=N'RLPhieu' AND a.doi_tuong_id=?
                """, Integer.class, Long.toString(f.ballot()))).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT nguoi_dung_id FROM dbo.nhat_ky_thao_tac
                WHERE loai_doi_tuong=N'RLPhieu' AND doi_tuong_id=?
                """, Long.class, Long.toString(f.ballot()))).isEqualTo(f.actor());
    }

    @Test
    void replacingAllScoresUsesOneSetSoAnIntermediateRedistributionCannotExceedTheCap() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("60", "40"));
        service.write(f.identity(), f.ballot(), false, () -> f.scores("40", "60"));

        assertThat(stored(f, "DiemCN")).containsExactly("40.0", "60.0");
        assertThat(detail(f).path("draftTotal").asText()).isEqualTo("100.0");
        assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED", "DRL_SELF_DRAFT_SAVED");
    }

    @Test
    void firstWriteCreatesMissingScoringRowsAndLeavesGuidanceWithoutAScoreRow() {
        Fixture f = fixture();
        jdbc.update("INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,3)", f.ballot(), f.firstCriterion());
        service.write(f.identity(), f.ballot(), false, () -> f.scores("4", "5"));

        assertThat(stored(f, "DiemCN")).containsExactly("4.0", "5.0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=? AND BieuMauCTID=?",
                Integer.class, f.ballot(), f.guidance())).isZero();
        assertThat(detail(f).path("scores")).hasSize(2);
    }

    @Test
    void invalidValuesAndCriterionSetsDoNotPartiallyReplaceTheLastDraft() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("3", "4"));
        List<List<CellInput>> invalid = List.of(f.scores("2.300", "4"), f.scores("100.04", "0"),
                f.scores("-1", "0"), f.scores("2,35", "0"),
                List.of(new CellInput(Long.toString(f.firstCriterion()), "1")),
                List.of(new CellInput(Long.toString(f.firstCriterion()), "1"), new CellInput(Long.toString(f.firstCriterion()), "2")),
                List.of(new CellInput(Long.toString(f.firstCriterion()), "1"), new CellInput(Long.toString(f.guidance()), "2")));
        for (List<CellInput> scores : invalid) {
            rejects("DRL_SCORE_DETAIL_INVALID", () -> service.write(f.identity(), f.ballot(), false, () -> scores));
        }
        rejects("DRL_SCORE_TOTAL_EXCEEDED", () -> service.write(f.identity(), f.ballot(), true, () -> f.scores("60", "60")));

        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
        assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED");
    }

    @Test
    void auditFailureRollsBackBothTheNewRowsAndTheConfirmationFlag() {
        Fixture f = fixture();
        UserIdentity actorMissingFromDatabase = new UserIdentity(-1, f.student(), null);
        assertThatThrownBy(() -> service.write(actorMissingFromDatabase, f.ballot(), true, () -> f.scores("2.35", null)))
                .isInstanceOf(RuntimeException.class).hasStackTraceContaining("fk_nhat_ky_thao_tac_nguoi_dung_id");

        assertThat(detail(f).path("draftState").asText()).isEqualTo("NOT_SAVED");
        assertThat(detail(f).path("selfConfirmedAt").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", Integer.class, f.ballot())).isZero();
        assertThat(audit(f)).isEmpty();
    }

    @Test
    void auditFailureRestoresThePreviousDraftInsteadOfLeavingTheNewScores() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("3", "4"));
        assertThatThrownBy(() -> service.write(new UserIdentity(-1, f.student(), null), f.ballot(), true,
                () -> f.scores("2.35", null))).isInstanceOf(RuntimeException.class);

        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
        assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED");
    }

    @Test
    void confirmedBallotsRejectEvenAnUnchangedSecondConfirmationAndPreserveClassScores() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), true, () -> f.scores("3", "4"));
        jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop=1 WHERE PhieuID=?", f.ballot());
        String confirmedAt = detail(f).path("selfConfirmedAt").asText();

        rejects("DRL_INDIVIDUAL_SCORE_CONFIRMED", () -> service.write(f.identity(), f.ballot(), true, () -> f.scores("3", "4")));
        rejects("DRL_INDIVIDUAL_SCORE_CONFIRMED", () -> service.write(f.identity(), f.ballot(), false, () -> f.scores("5", "6")));

        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
        assertThat(stored(f, "DiemLop")).containsExactly("1.0", "1.0");
        assertThat(detail(f).path("selfConfirmedAt").asText()).isEqualTo(confirmedAt);
        assertThat(audit(f)).containsExactly("DRL_SELF_CONFIRMED");
    }

    @Test
    void anotherOwnerAndDraftRoundAreHiddenBeforeCheckingEffectivePermissions() {
        Fixture f = fixture();
        rejects("RESOURCE_NOT_FOUND", () -> service.detail(f.identity(), f.otherBallot()));
        rejects("RESOURCE_NOT_FOUND", () -> service.write(f.identity(), f.otherBallot(), false, () -> f.scores("1", "2")));
        Fixture draft = fixture(false);
        rejects("RESOURCE_NOT_FOUND", () -> service.detail(draft.identity(), draft.ballot()));
        assertThat(tree(service.list(draft.identity(), "ACTIVE", 0, 20)).path("items")).isEmpty();
        assertThat(tree(service.list(f.identity(), "ACTIVE", 0, 20)).path("items")).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void movingTheStartToTheFutureHidesAllScoresWithoutChangingConfirmationFacts(boolean confirm) {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), confirm, () -> f.scores("3", "4"));
        String confirmedAt = detail(f).path("selfConfirmedAt").asText();
        jdbc.update("UPDATE dbo.RLDot SET BatDauSV=DATEADD(hour,1,SYSDATETIMEOFFSET()) WHERE ID=?", f.round());

        JsonNode hidden = detail(f);
        assertThat(hidden.path("draftState").asText()).isEqualTo("HIDDEN");
        assertThat(hidden.path("selfTotal").isNull()).isTrue();
        assertThat(hidden.path("draftTotal").isNull()).isTrue();
        assertThat(hidden.path("selfConfirmed").asBoolean()).isEqualTo(confirm);
        assertThat(hidden.path("selfConfirmedAt").asText()).isEqualTo(confirmedAt);
        for (JsonNode score : hidden.path("scores")) {
            assertThat(score.path("selfScore").isNull()).isTrue();
        }
        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
        String error = confirm ? "DRL_INDIVIDUAL_SCORE_CONFIRMED" : "ACTION_FORBIDDEN_IN_STATE";
        rejects(error, () -> service.write(f.identity(), f.ballot(), false, () -> f.scores("5", "6")));
    }

    @Test
    void expiryKeepsTheDraftWhileAnExtensionRestoresTheUnconfirmedComparisonTotal() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("3", "4"));
        expire(f);
        assertThat(detail(f).path("selfTotal").asText()).isEqualTo("0.0");
        assertThat(detail(f).path("draftTotal").asText()).isEqualTo("7.0");
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
        rejects("ACTION_FORBIDDEN_IN_STATE", () -> service.write(f.identity(), f.ballot(), true, () -> f.scores("5", "6")));

        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?", f.ballot());
        assertThat(detail(f).path("extendedDeadline").asBoolean()).isTrue();
        assertThat(detail(f).path("selfTotal").isNull()).isTrue();
        service.write(f.identity(), f.ballot(), true, () -> f.scores("5", "6"));
        assertThat(detail(f).path("selfTotal").asText()).isEqualTo("11.0");
        assertThat(stored(f, "DiemCN")).containsExactly("5.0", "6.0");
    }

    @Test
    void closingTheClassKeepsThePrivateDraftButMakesTheUnconfirmedComparisonZero() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("3", "4"));
        jdbc.update("""
                UPDATE dbo.RLDot SET BatDauSV=DATEADD(hour,-3,SYSDATETIMEOFFSET()),
                    KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()), BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()) WHERE ID=?
                """, f.round());
        new TransactionTemplate(transactions).executeWithoutResult(tx -> DrlDossierFixture.closeClass(jdbc, f.classRound()));

        assertThat(detail(f).path("selfTotal").asText()).isEqualTo("0.0");
        assertThat(detail(f).path("draftTotal").asText()).isEqualTo("7.0");
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
        rejects("DRL_CLASS_RESULT_LOCKED", () -> service.write(f.identity(), f.ballot(), true, () -> f.scores("5", "6")));
        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
    }

    @Test
    void aPublishedRoundMovesToHistoryAndRejectsWritesBeforeCheckingClassLock() {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("3", "4"));
        jdbc.update("""
                UPDATE dbo.RLDot SET BatDauSV=DATEADD(hour,-3,SYSDATETIMEOFFSET()),
                    KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()), BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()) WHERE ID=?
                """, f.round());
        new TransactionTemplate(transactions).executeWithoutResult(tx ->
                DrlSqlTestSupport.publishDossier(jdbc, f.round(), f.facultyRound(), f.classRound(), f.actor()));

        assertThat(tree(service.list(f.identity(), "ACTIVE", 0, 20)).path("items")).isEmpty();
        JsonNode history = tree(service.list(f.identity(), "HISTORY", 0, 20)).path("items");
        assertThat(history).hasSize(1);
        assertThat(history.get(0).path("roundStatus").asText()).isEqualTo("PUBLISHED");
        assertThat(history.get(0).path("published").asBoolean()).isTrue();
        assertThat(history.get(0).has("supportingFileId")).isFalse();
        assertThat(history.get(0).path("officeTotal").isNull()).isTrue();
        assertThat(history.get(0).path("allowedActions")).isEmpty();
        rejects("ROUND_READ_ONLY", () -> service.write(f.identity(), f.ballot(), true, () -> f.scores("5", "6")));
        assertThat(detail(f).path("draftTotal").asText()).isEqualTo("7.0");
    }

    @Test
    void aLegacyFractionalCeilingIsCheckedAgainAfterHalfUpRounding() {
        long legacy = new TransactionTemplate(transactions).execute(tx -> DrlFormFixture.legacyFormWithCeiling(jdbc, "2.35"));
        Fixture f = fixture(true, legacy);
        List<CellInput> valid = List.of(new CellInput(Long.toString(f.firstCriterion()), "2.3"));
        service.write(f.identity(), f.ballot(), false, () -> valid);

        rejects("DRL_SCORE_DETAIL_INVALID", () -> service.write(f.identity(), f.ballot(), true,
                () -> List.of(new CellInput(Long.toString(f.firstCriterion()), "2.35"))));

        assertThat(stored(f, "DiemCN")).containsExactly("2.3");
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
        assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aWaitingWriteRechecksTheConfirmationAfterTheOtherTransactionCommits(boolean firstConfirms) throws Exception {
        Fixture f = fixture();
        var payloadReached = new CountDownLatch(1);
        var releasePayload = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> service.write(f.identity(), f.ballot(), !firstConfirms, () -> {
                payloadReached.countDown();
                await(releasePayload);
                return f.scores("5", "6");
            }));
            assertThat(payloadReached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                service.write(f.identity(), f.ballot(), firstConfirms, () -> f.scores("3", "4"));
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                releasePayload.countDown();
                awaitBlocked(waiting, ownerSession);
                transactions.commit(owner);
            } finally {
                releasePayload.countDown();
                if (!owner.isCompleted()) {
                    transactions.rollback(owner);
                }
            }
            if (firstConfirms) {
                rejectsFuture("DRL_INDIVIDUAL_SCORE_CONFIRMED", waiting);
                assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
                assertThat(audit(f)).containsExactly("DRL_SELF_CONFIRMED");
            } else {
                waiting.get(10, TimeUnit.SECONDS);
                assertThat(stored(f, "DiemCN")).containsExactly("5.0", "6.0");
                assertThat(audit(f)).containsExactly("DRL_SELF_DRAFT_SAVED", "DRL_SELF_CONFIRMED");
            }
            assertThat(detail(f).path("selfConfirmed").asBoolean()).isTrue();
        }
    }

    @Test
    void aWaitingWriteRechecksRevokedPermissionAndLeavesNoScoresOrAudit() throws Exception {
        Fixture f = fixture();
        var revoked = new AtomicBoolean();
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(invocation -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        withWaitingWrite(f, () -> revoked.set(true), () -> f.scores("3", "4"), "PERMISSION_REVOKED_OR_CHANGED");
        assertThat(audit(f)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieuDiemCT WHERE PhieuID=?", Integer.class, f.ballot())).isZero();
    }

    @Test
    void twoConfirmationsCannotBothCommitEvenWhenTheySubmitTheSameScores() throws Exception {
        Fixture f = fixture();
        var payloadReached = new CountDownLatch(1);
        var releasePayload = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> service.write(f.identity(), f.ballot(), true, () -> {
                payloadReached.countDown();
                await(releasePayload);
                return f.scores("3", "4");
            }));
            assertThat(payloadReached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                service.write(f.identity(), f.ballot(), true, () -> f.scores("3", "4"));
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                releasePayload.countDown();
                awaitBlocked(waiting, ownerSession);
                transactions.commit(owner);
            } finally {
                releasePayload.countDown();
                if (!owner.isCompleted()) {
                    transactions.rollback(owner);
                }
            }
            rejectsFuture("DRL_INDIVIDUAL_SCORE_CONFIRMED", waiting);
        }
        assertThat(audit(f)).containsExactly("DRL_SELF_CONFIRMED");
        assertThat(stored(f, "DiemCN")).containsExactly("3.0", "4.0");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void listAndDetailWaitForAConfirmationToCommitAndNeverMixItsFlagAndScores(boolean list) throws Exception {
        Fixture f = fixture();
        service.write(f.identity(), f.ballot(), false, () -> f.scores("40", "60"));
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<JsonNode> reader;
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                service.write(f.identity(), f.ballot(), true, () -> f.scores("2.35", null));
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                reader = executor.submit(() -> list
                        ? tree(service.list(f.identity(), "ACTIVE", 0, 20)).path("items").get(0) : detail(f));
                awaitBlocked(reader, ownerSession);
                transactions.commit(owner);
            } finally {
                if (!owner.isCompleted()) {
                    transactions.rollback(owner);
                }
            }
            JsonNode result = reader.get(10, TimeUnit.SECONDS);
            assertThat(result.path("selfConfirmed").asBoolean()).isTrue();
            assertThat(result.path("draftState").asText()).isEqualTo("CONFIRMED");
            assertThat(result.path("selfTotal").asText()).isEqualTo("2.4");
            assertThat(result.path("selfConfirmedAt").isTextual()).isTrue();
            if (!list) {
                assertThat(result.path("draftTotal").asText()).isEqualTo("2.4");
                assertThat(result.path("scores").get(0).path("selfScore").asText()).isEqualTo("2.4");
                assertThat(result.path("scores").get(1).path("selfScore").asText()).isEqualTo("0.0");
            }
        }
    }

    @Test
    void aWriterExcludesNewReadersBeforeChangingChildrenSoConfirmationCannotDeadlockOnAnUpgrade() throws Exception {
        Fixture f = fixture();
        var writerHasBallotLock = new CountDownLatch(1);
        var continueWriter = new CountDownLatch(1);
        var checks = new AtomicInteger();
        var writerSession = new AtomicInteger();
        when(access.checkDynamic(any(), any(), anyString())).thenAnswer(invocation -> {
            if ("drl.self.interact".equals(invocation.getArgument(2)) && checks.incrementAndGet() == 2) {
                writerSession.set(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                writerHasBallotLock.countDown();
                await(continueWriter);
            }
            return AuthorizationDecision.allow();
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> writer = executor.submit(() -> service.write(f.identity(), f.ballot(), true, () -> f.scores("2.35", null)));
            try {
                assertThat(writerHasBallotLock.await(5, TimeUnit.SECONDS)).isTrue();
                Future<JsonNode> reader = executor.submit(() -> detail(f));
                awaitBlocked(reader, writerSession.get());
                continueWriter.countDown();
                writer.get(10, TimeUnit.SECONDS);
                JsonNode completed = reader.get(10, TimeUnit.SECONDS);
                assertThat(completed.path("selfConfirmed").asBoolean()).isTrue();
                assertThat(completed.path("selfTotal").asText()).isEqualTo("2.4");
                assertThat(completed.path("draftTotal").asText()).isEqualTo("2.4");
            } finally {
                continueWriter.countDown();
            }
        }
    }

    @Test
    void aWaitingWriteUsesTheLatestRevokedDeadlineInsteadOfThePrecheckDeadline() throws Exception {
        Fixture f = fixture();
        expire(f);
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,1,SYSDATETIMEOFFSET()) WHERE ID=?", f.ballot());
        withWaitingWrite(f, () -> jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=NULL WHERE ID=?", f.ballot()),
                () -> f.scores("3", "4"), "ACTION_FORBIDDEN_IN_STATE");
        assertThat(audit(f)).isEmpty();
        assertThat(detail(f).path("selfTotal").asText()).isEqualTo("0.0");
    }

    @Test
    void aWaitingWriteUsesServerTimeAfterWaitingPastTheDeadline() throws Exception {
        Fixture f = fixture();
        jdbc.update("UPDATE dbo.RLDot SET KetThucSV=DATEADD(second,3,SYSDATETIMEOFFSET()) WHERE ID=?", f.round());
        withWaitingWrite(f, () -> {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (jdbc.queryForObject("SELECT CASE WHEN SYSDATETIMEOFFSET()>=KetThucSV THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?",
                    Integer.class, f.round()) == 0) {
                if (System.nanoTime() > until) {
                    throw new AssertionError("SQL server deadline was not reached");
                }
                pause();
            }
        }, () -> f.scores("3", "4"), "ACTION_FORBIDDEN_IN_STATE");
        assertThat(audit(f)).isEmpty();
        assertThat(detail(f).path("selfConfirmed").asBoolean()).isFalse();
    }

    @Test
    void anExtensionGrantedWhileWaitingLetsTheStudentConfirmAfterTheCommonDeadline() throws Exception {
        Fixture f = fixture();
        jdbc.update("UPDATE dbo.RLDot SET KetThucSV=DATEADD(second,3,SYSDATETIMEOFFSET()) WHERE ID=?", f.round());
        withWaitingWrite(f, () -> {
            jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?", f.ballot());
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (jdbc.queryForObject("SELECT CASE WHEN SYSDATETIMEOFFSET()>=KetThucSV THEN 1 ELSE 0 END FROM dbo.RLDot WHERE ID=?",
                    Integer.class, f.round()) == 0) {
                if (System.nanoTime() > until) {
                    throw new AssertionError("SQL server common deadline was not reached");
                }
                pause();
            }
        }, () -> f.scores("3", "4"), null);
        assertThat(detail(f).path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(detail(f).path("extendedDeadline").asBoolean()).isTrue();
        assertThat(audit(f)).containsExactly("DRL_SELF_CONFIRMED");
    }

    private void withWaitingWrite(Fixture f, Runnable changeWhileWaiting,
                                  java.util.function.Supplier<List<CellInput>> payload, String expectedError) throws Exception {
        var payloadReached = new CountDownLatch(1);
        var releasePayload = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = executor.submit(() -> service.write(f.identity(), f.ballot(), true, () -> {
                payloadReached.countDown();
                await(releasePayload);
                return payload.get();
            }));
            assertThat(payloadReached.await(5, TimeUnit.SECONDS)).isTrue();
            var owner = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH(XLOCK,HOLDLOCK) WHERE ID=?", Long.class, f.round());
                int ownerSession = jdbc.queryForObject("SELECT @@SPID", Integer.class);
                releasePayload.countDown();
                awaitBlocked(waiting, ownerSession);
                changeWhileWaiting.run();
                transactions.commit(owner);
            } finally {
                releasePayload.countDown();
                if (!owner.isCompleted()) {
                    transactions.rollback(owner);
                }
            }
            if (expectedError == null) {
                waiting.get(10, TimeUnit.SECONDS);
            } else {
                rejectsFuture(expectedError, waiting);
            }
        }
    }

    private static void rejectsFuture(String expectedCode, Future<?> waiting) throws Exception {
        try {
            waiting.get(10, TimeUnit.SECONDS);
            throw new AssertionError("Expected competing write to reject with " + expectedCode);
        } catch (ExecutionException failure) {
            assertThat(failure.getCause()).isInstanceOfSatisfying(DrlProblem.class,
                    problem -> assertThat(problem.errorCode()).isEqualTo(expectedCode));
        }
    }

    private static void awaitBlocked(Future<?> waiting, int ownerSession) throws Exception {
        try (var observerConnection = database.getConnection()) {
            JdbcTemplate observer = DrlSqlTestSupport.jdbc(observerConnection);
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < until) {
                if (waiting.isDone()) {
                    waiting.get(1, TimeUnit.SECONDS);
                    throw new AssertionError("Competing write finished before lock release");
                }
                if (observer.queryForObject("""
                        SELECT COUNT(*) FROM sys.dm_exec_requests
                        WHERE blocking_session_id=? AND database_id=DB_ID() AND wait_type LIKE 'LCK_M_%'
                        """, Integer.class, ownerSession) > 0) {
                    return;
                }
                Thread.sleep(20);
            }
            throw new AssertionError("Competing SQL transaction never waited on the owner session");
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Payload was not released");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void expire(Fixture f) {
        jdbc.update("UPDATE dbo.RLDot SET KetThucSV=DATEADD(second,-1,SYSDATETIMEOFFSET()) WHERE ID=?", f.round());
    }

    private static void rejects(String expectedCode, Runnable command) {
        assertThatThrownBy(command::run).isInstanceOfSatisfying(DrlProblem.class,
                problem -> assertThat(problem.errorCode()).isEqualTo(expectedCode));
    }

    private static List<String> stored(Fixture f, String column) {
        String selected = switch (column) {
            case "DiemCN" -> "DiemCN";
            case "DiemLop" -> "DiemLop";
            default -> throw new IllegalArgumentException("Unexpected score column");
        };
        return jdbc.query("SELECT " + selected + " FROM dbo.RLPhieuDiemCT WHERE PhieuID=? ORDER BY BieuMauCTID",
                (row, index) -> row.getBigDecimal(1) == null ? null : row.getBigDecimal(1).setScale(1).toPlainString(), f.ballot());
    }

    private JsonNode detail(Fixture f) {
        return tree(service.detail(f.identity(), f.ballot()));
    }

    private static JsonNode tree(Object value) {
        return JSON.valueToTree(value);
    }

    private static List<String> audit(Fixture f) {
        return jdbc.queryForList("SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'RLPhieu' AND doi_tuong_id=? ORDER BY id",
                String.class, Long.toString(f.ballot()));
    }

    private static Fixture fixture() {
        return fixture(true);
    }

    private static Fixture fixture(boolean open) {
        return fixture(open, null);
    }

    private static Fixture fixture(boolean open, Long existingForm) {
        return new TransactionTemplate(transactions).execute(tx -> {
            String code = "D108-" + UUID.randomUUID();
            long form = existingForm == null ? DrlFormFixture.call(jdbc, null, """
                    {"formCode":"%s","title":"Synthetic DRL-108","maxScore":"100","groups":[
                      {"displayOrder":1,"name":"Nhóm tự đánh giá","maxScore":"100","criteria":[
                        {"criterionCode":"A","kind":"SCORING","displayOrder":1,"content":"Tiêu chí A","maxScore":"100"},
                        {"criterionCode":"B","kind":"SCORING","displayOrder":2,"content":"Tiêu chí B","maxScore":"100"},
                        {"criterionCode":"NOTE","kind":"GUIDANCE","displayOrder":3,"content":"Hướng dẫn","maxScore":null,"parentCriterionCode":"A"}
                      ]}
                    ],"ratingThresholds":[{"minScore":"0","label":"Kiểm thử"}]}
                    """.formatted(code)).id() : existingForm;
            long term = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code);
            long faculty = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", code);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code, faculty);
            long student = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "001" + code, classroom);
            long otherStudent = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "002" + code, classroom);
            long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", code);
            long round = insert(jdbc, """
                    INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                    SELECT ?,N'Synthetic DRL-108',?,?,DATEADD(day,-1,t),DATEADD(hour,2,t),DATEADD(hour,3,t),DATEADD(day,1,t)
                    FROM (VALUES(SYSDATETIMEOFFSET())) AS schedule(t)
                    """, code, term, form);
            long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", round, faculty);
            long classRound = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", facultyRound, classroom);
            long ballot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", classRound, student, term);
            long otherBallot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", classRound, otherStudent, term);
            if (open) {
                jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            }
            return new Fixture(actor, student, otherStudent, form, round, facultyRound, classRound, ballot, otherBallot,
                    DrlFormFixture.criterionId(jdbc, form, 1, existingForm == null ? "A" : "SCORE"),
                    existingForm == null ? DrlFormFixture.criterionId(jdbc, form, 1, "B") : 0,
                    existingForm == null ? DrlFormFixture.criterionId(jdbc, form, 1, "NOTE") : 0);
        });
    }
}
