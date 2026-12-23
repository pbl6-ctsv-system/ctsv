package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.entity.decision.DecisionLine;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.publication.Publication;
import pbl6.ctsv.mghp.repository.backpay.BackpayRepository;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;
import pbl6.ctsv.mghp.repository.reports.ReportsRepository;
import pbl6.ctsv.mghp.service.publication.PortalReads;
import pbl6.ctsv.mghp.service.publication.PublicationReads;
import pbl6.ctsv.mghp.service.publication.PublicationService;
import pbl6.ctsv.mghp.service.publication.PublicationWorker;

/**
 * SQL component verification on the authorized clone after the desktop council fixture.
 * No public publish command, CA receipt, signed PDF or network call is fabricated.
 * The publication envelope exists only inside a rolled-back transaction to exercise
 * result/outbox/Portal persistence independently of the unchanged signing precondition.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = {pbl6.ctsv.CtsvApplication.class, SisApplicationHttpIT.Config.class},
        properties = {"spring.profiles.active=dev", "server.address=127.0.0.1", "server.ssl.enabled=false",
                "ctsv.mghp.applications.enabled=true", "ctsv.mghp.publication.worker.enabled=false"})
class SisPublicationIdentityIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired DecisionRepository decisions;
    @Autowired PublicationRepository publications;
    @Autowired PublicationService service;
    @Autowired PublicationWorker worker;
    @Autowired PublicationReads publicationReads;
    @Autowired PortalReads portal;
    @Autowired BackpayRepository backpay;
    @Autowired ReportsRepository reports;

    @Test void sisResultsReachPortalBackpayAndReportsWithoutAProcessAndWorkerReplayIsIdempotent() {
        long before = count("mghp_ket_qua_hoc_ky");
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var version = councilVersion();
            assertThat(publicationReads.context(version.id).body().get("canPublish"))
                    .as("Missing real signatures must still block the public publish command").isEqualTo(false);
            var envelope = envelope(version);
            var lines = decisions.children(DecisionLine.class, "versionId", version.id);
            assertThat(lines).hasSize(2).allSatisfy(line -> assertThat(line.processId).isNull());
            for (var line : lines) service.apply(line, envelope, version.lockedBy, envelope.publishedAt);
            var results = publications.results(envelope.id);
            assertThat(results).hasSize(2).allSatisfy(result -> {
                assertThat(result.processId).isNull();
                assertThat(result.programId).isNotNull();
            });
            var jobs = jdbc.queryForList("SELECT id FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? ORDER BY id", Long.class, envelope.id);
            assertThat(jobs).hasSize(2);
            worker.lock();
            for (long id : jobs) { worker.apply(id); worker.apply(id); }
            assertThat(publications.portalStatus(envelope)).isEqualTo("ready");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=?", Integer.class, envelope.id)).isEqualTo(2);
            for (var line : lines) {
                long profile = ((Number) portal.source(line.studentId).get("id")).longValue();
                assertThat(profile).as("Fixture distinguishes Portal profile PK from canonical student PK").isNotEqualTo(line.studentId);
                assertThat(portal.results(line.studentId, null)).singleElement().satisfies(row -> {
                    assertThat(row.get("processCode")).isNull();
                    assertThat(row.get("programId")).isNotNull();
                    assertThat(row.get("programName")).isNotNull();
                });
                assertThat(backpay.source(80060, line.studentId)).singleElement()
                        .satisfies(row -> assertThat(row.get("processId")).isNull());
            }
            var cases = reports.cases(new ReportsFilter("operations", null, null, 80060L, List.of()));
            assertThat(cases).hasSize(10);
            assertThat(cases.stream().filter(row -> row.published()).count()).isEqualTo(2);
        });
        assertThat(count("mghp_ket_qua_hoc_ky")).as("No test result remains after rollback").isEqualTo(before);
    }

    @Test void failureAfterResultAndOutboxCreationRollsBackAllSideEffects() {
        var tables = List.of("mghp_cong_bo", "mghp_quyen_huong", "mghp_bien_dong_quyen_huong", "mghp_ket_qua_hoc_ky", "cong_sv_su_kien_cap_nhat");
        var before = tables.stream().map(this::count).toList();
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            var version = councilVersion();
            var envelope = envelope(version);
            service.apply(decisions.children(DecisionLine.class, "versionId", version.id).getFirst(), envelope, version.lockedBy, envelope.publishedAt);
            throw new IllegalStateException("Intentional component-test rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("Intentional component-test rollback");
        assertThat(tables.stream().map(this::count).toList()).isEqualTo(before);
    }

    private DecisionVersion councilVersion() {
        long id = jdbc.queryForObject("SELECT id FROM dbo.mghp_phien_ban_qd WHERE ma_qd_luc_chot=N'SIS-2610-KIEM-TRA-LIEN-KET' AND trang_thai=N'locked'", Long.class);
        return decisions.find(DecisionVersion.class, id);
    }

    private Publication envelope(DecisionVersion version) {
        var row = new Publication();
        row.versionId = version.id;
        row.code = "SIS-ROLLBACK-ONLY-" + UUID.randomUUID();
        row.hash = version.hash;
        row.actor = version.lockedBy;
        row.publishedAt = OffsetDateTime.now(ZoneOffset.UTC);
        row.createdAt = row.publishedAt;
        row.note = "SQL component fixture, rolled back; not a signed publication.";
        return publications.save(row);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo." + table, Long.class);
    }
}
