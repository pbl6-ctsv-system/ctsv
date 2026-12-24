package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.PATH;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.REASON;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.UTC;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.auditActions;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineAudit;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.managerActor;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.openRoster;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

@Tag("drl-sql")
class DrlBulkDeadlineIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetDefaults() {
        DrlRoundTestSupport.resetDefaults();
    }

    private static ObjectNode request(Instant end, long... ids) {
        var body = JSON.createObjectNode().put("extendedSelfDeadline", UTC.format(end)).put("reason", REASON);
        var ballots = body.putArray("ballotIds");
        for (long id : ids) {
            ballots.add(Long.toString(id));
        }
        return body;
    }

    private static ResultActions send(long actor, long round, ObjectNode body, boolean preview) throws Exception {
        var path = PATH + "/" + round + "/han-tu-danh-gia";
        return mvc.perform(as(actor, (preview ? post(path + "/kiem-tra") : patch(path))
                .contentType(MediaType.APPLICATION_JSON).content(body.toString())));
    }

    @Test
    void appliesFourteenThousandBallotsWithTwoAuditDetailsEach() {
        long actor = managerActor();
        DrlManagementWebFixture.fixtures.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var data = DrlDossierFixture.createWithRevision(jdbc);
            jdbc.update("""
                    DECLARE @students TABLE (id bigint PRIMARY KEY);
                    INSERT dbo.sinh_vien (mssv, lop_hien_tai_id)
                    OUTPUT inserted.id INTO @students
                    SELECT CONCAT('D02-', NEWID()), l.LopID
                    FROM dbo.RLLopDot l CROSS JOIN GENERATE_SERIES(1, 13998) n WHERE l.ID = ?;
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID) SELECT ?, id, ? FROM @students;
                    UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?;
                    """, data.root(), data.root(), data.term(), data.round());
            long[] ids = jdbc.queryForList("SELECT ID FROM dbo.RLPhieu WHERE LopDotID=?", Long.class, data.root())
                    .stream().mapToLong(Long::longValue).toArray();
            assertThat(ids).hasSize(14_000);
            var body = request(Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS), ids);
            try {
                send(actor, data.round(), body, true).andExpect(status().isOk())
                        .andExpect(jsonPath("$.eligibleCount").value(ids.length));
                send(actor, data.round(), body, false).andExpect(status().isOk())
                        .andExpect(jsonPath("$.updatedCount").value(ids.length));
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a
                    JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON d.nhat_ky_id=a.id
                    WHERE a.nguoi_dung_id=? AND a.hanh_dong='CAP_HAN_SV'
                    """, Integer.class, actor)).isEqualTo(2 * ids.length);
        });
    }

    @Test
    void previewDoesNotWriteAndApplyingTwiceNeverDuplicatesAudit() throws Exception {
        var data = openRoster();
        long actor = managerActor();
        var end = Instant.now().plus(8, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        var body = request(end, data.second(), data.first());
        send(actor, data.round(), body, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.roundId").value(Long.toString(data.round())))
                .andExpect(jsonPath("$.selectedCount").value(2))
                .andExpect(jsonPath("$.eligibleCount").value(2))
                .andExpect(jsonPath("$.updatedCount").value(0));
        assertThat(auditActions(actor)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(HanGiaHanSV) FROM dbo.RLPhieu WHERE LopDotID=?",
                Integer.class, data.root())).isZero();
        send(actor, data.round(), body, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(2))
                .andExpect(jsonPath("$.updatedCount").value(2));
        send(actor, data.round(), body, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.unchangedCount").value(2))
                .andExpect(jsonPath("$.updatedCount").value(0));
        assertThat(auditActions(actor)).containsExactly("CAP_HAN_SV", "CAP_HAN_SV");
        for (long id : new long[]{data.first(), data.second()}) {
            assertThat(deadlineAudit(actor, id, "HanGiaHanSV")).singleElement().satisfies(audit -> {
                assertThat(audit.reason()).isEqualTo(REASON);
                assertThat(audit.oldValue()).isNull();
                assertThat(audit.newValue()).isEqualTo(end);
            });
            assertThat(deadlineAudit(actor, id, "HanHieuLucSV")).singleElement().satisfies(audit -> {
                assertThat(audit.oldValue()).isBefore(end);
                assertThat(audit.newValue()).isEqualTo(end);
            });
        }
    }

    @Test
    void rechecksEachBallotAndKeepsLongerExtensionsAcrossExplicitSelections() throws Exception {
        var data = openRoster();
        long actor = managerActor();
        var upper = Instant.parse(DrlRoundTestSupport.deadline(actor, data).required("classDeadline").asText());
        var proposed = upper.minusSeconds(3600);
        var body = request(proposed, data.first(), data.second());
        send(actor, data.round(), body, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(2));
        send(actor, data.round(), request(upper, data.first()), false).andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(HanGiaHanSV) FROM dbo.RLPhieu WHERE ID=?",
                Integer.class, data.second())).isZero();
        var earlier = proposed.minusSeconds(7200);
        send(actor, data.round(), request(earlier, data.second()), false).andExpect(status().isOk());
        send(actor, data.round(), body, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedCount").value(2))
                .andExpect(jsonPath("$.confirmedCount").value(0))
                .andExpect(jsonPath("$.lockedCount").value(0))
                .andExpect(jsonPath("$.unchangedCount").value(1))
                .andExpect(jsonPath("$.eligibleCount").value(1))
                .andExpect(jsonPath("$.updatedCount").value(1));
        assertThat(Instant.parse(DrlRoundTestSupport.deadline(actor, data).required("extendedSelfDeadline").asText()))
                .isEqualTo(upper);
        assertThat(auditActions(actor)).containsExactly("CAP_HAN_SV", "CAP_HAN_SV", "SUA_HAN_SV");
        for (String field : List.of("HanGiaHanSV", "HanHieuLucSV")) {
            var history = deadlineAudit(actor, data.second(), field);
            assertThat(history).hasSize(2);
            assertThat(history.getLast().oldValue()).isEqualTo(earlier);
            assertThat(history.getLast().newValue()).isEqualTo(proposed);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void validatesPermissionsScopeTimeAndBodyBeforeUpdatingAnything(boolean preview) throws Exception {
        var data = DrlRoundTestSupport.openRosterDuringSelfAssessment();
        var other = openRoster();
        long actor = managerActor();
        long reader = DrlRoundTestSupport.actor("drl.round.read");
        var current = DrlRoundTestSupport.deadline(actor, data);
        var upper = Instant.parse(current.required("classDeadline").asText());
        var common = Instant.parse(current.required("commonSelfDeadline").asText());
        send(reader, data.round(), JSON.createObjectNode(), preview).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        for (long invalid : new long[]{other.first(), Long.MAX_VALUE}) {
            send(actor, data.round(), request(upper, data.first(), invalid), preview)
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.updatedCount").doesNotExist());
        }
        for (Instant invalid : List.of(common, upper.plusNanos(100))) {
            send(actor, data.round(), request(invalid, data.first()), preview)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        }
        send(actor, other.round(), request(Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS),
                other.first()), preview).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        var numeric = request(upper);
        numeric.withArray("ballotIds").add(data.first());
        var oversized = request(upper);
        var ids = oversized.withArray("ballotIds");
        for (int i = 1; i <= 20_001; i++) {
            ids.add(Integer.toString(i));
        }
        for (var invalid : List.of(numeric, oversized, request(upper), request(upper, data.first(), data.first()),
                request(upper, data.first()).putNull("extendedSelfDeadline"),
                request(upper, data.first()).put("reason", "   abc   "),
                request(upper, data.first()).put("reason", "a".repeat(501)),
                request(upper, data.first()).put("extra", true))) {
            send(actor, data.round(), invalid, preview).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
        assertThat(auditActions(actor)).isEmpty();
        assertThat(DrlRoundTestSupport.deadline(actor, data)).isEqualTo(current);
    }

    @Test
    void draftAndPublishedRoundsCannotBeExtended() throws Exception {
        var data = DrlRoundTestSupport.roster();
        long actor = managerActor();
        var body = request(Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS), data.first());
        for (boolean published : new boolean[]{false, true}) {
            if (published) {
                DrlRoundTestSupport.markPublished(actor, data);
            }
            for (boolean preview : new boolean[]{true, false}) {
                send(actor, data.round(), body, preview).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));
            }
        }
        assertThat(auditActions(actor)).isEmpty();
    }

    @Test
    void losingPermissionAtTheFinalCheckRollsBackEveryDeadlineAndAudit() throws Exception {
        long actor = managerActor();
        var data = openRoster();
        var end = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS);
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(call -> auditActions(actor).isEmpty()
                ? AuthorizationDecision.allow() : AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        send(actor, data.round(), request(end, data.first(), data.second()), false)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(HanGiaHanSV) FROM dbo.RLPhieu WHERE LopDotID=?",
                Integer.class, data.root())).isZero();
        assertThat(auditActions(actor)).isEmpty();
    }
}
