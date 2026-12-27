package pbl6.ctsv.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A separate functional continuation. It never turns a failed k6 measurement into PASS. */
class MghpQualityRecoveryIT extends MghpQualityHttpIT {
    Path loadDirectory;
    JsonNode load;

    @Override
    @BeforeAll
    void fixture() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DB_NAME()", String.class)).isEqualTo("ctsv_mghp_quality_test");
        Path run = Path.of(System.getenv("MGHP_QUALITY_RUN_DIR")).toAbsolutePath().normalize();
        loadDirectory = Path.of(System.getenv("MGHP_QUALITY_LOAD_DIR")).toAbsolutePath().normalize();
        assertThat(loadDirectory.startsWith(run.resolve("k6"))).isTrue();
        assertThat(Files.isRegularFile(loadDirectory.resolve("result.json"))).isTrue();
        load = JSON.readTree(Files.readString(loadDirectory.resolve("ready.json")));
        assertThat(load.path("database").asText()).isEqualTo("ctsv_mghp_quality_test");
        assertThat(load.path("mode").asText()).isIn("stress", "spike");
        assertThat(load.path("cases").size()).isEqualTo(200);
        workingRound = load.path("roundId").asLong();
        semesterId = load.path("semesterId").asLong();
        assertThat(jdbc.queryForObject("SELECT ma_dot_xet FROM dbo.mghp_dot_xet WHERE id=?", String.class, workingRound))
                .isEqualTo(load.path("profile").asText() + "-DOT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=?", Integer.class, workingRound)).isEqualTo(200);

        // The old k6 process is stopped. A separate fixture specialist continues through
        // real login/L1 authorization; existing credentials and business states stay intact.
        String username = load.path("specialist").asText();
        assertThat(username).startsWith(load.path("profile").asText().toLowerCase() + "-");
        transport = HttpClient.newBuilder().sslContext(AuthHttpIT.testTls).build();
        specialist = actor("continuation-cv", "cv_ctsv", "MGHP", false);
    }

    @Test
    void completesTheRemainingFiniteWorkflowWithoutChangingPerformanceEvidence() throws Exception {
        String originalMetrics = hash(loadDirectory.resolve("metrics.csv"));
        long filesBefore = jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.luot_tai_tep", Long.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'approved'", Integer.class, workingRound)).isEqualTo(180);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'rejected'", Integer.class, workingRound)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id WHERE h.dot_xet_id=? AND s.trang_thai=N'completed'", Integer.class, workingRound)).isEqualTo(60);
        var applications = jdbc.queryForList("SELECT id FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'approved' ORDER BY id", Long.class, workingRound);
        int additionallyConfirmed = 0;
        for (long applicationId : applications) {
            var latest = jdbc.queryForList("SELECT id,trang_thai_xu_ly AS state FROM dbo.mghp_danh_gia_dieu_kien WHERE ho_so_nguon_id=? AND dot_xet_id=? AND la_ban_hien_hanh=1", applicationId, workingRound);
            if (!latest.isEmpty() && "confirmed".equals(latest.getFirst().get("state"))) continue;
            Reply evaluation;
            if (latest.isEmpty()) {
                var detail = call("GET", MANAGER + "/ho-so/" + applicationId, null, specialist, null).expect(200).json();
                var context = call("GET", MANAGER + "/ho-so/" + applicationId + "/ngu-canh-xet-duyet", null, specialist, null).expect(200).json();
                String submission = context.path("submittedVersions").get(0).path("id").asText();
                var body = JSON.createObjectNode().put("applicationId", Long.toString(applicationId)).put("submissionId", submission)
                        .putNull("benefitId").putNull("updateSubmissionId").putNull("processId").put("semesterId", Long.toString(semesterId))
                        .put("policyVersionId", detail.path("policyVersionId").asText()).put("scopeCode", load.path("scopeCode").asText())
                        .put("result", "dat").putNull("reason").put("timeEvidence", "Tiếp tục kiểm nghiệp vụ sau khi kết thúc phép đo tải")
                        .put("ageReferenceDate", "2026-09-01").put("birthDateUsed", "2006-01-15").putNull("statusHistoryId").putNull("trainingResolution");
                body.putArray("criteria");
                var evidence = body.putArray("evidence");
                for (var document : context.path("documents")) if (submission.equals(document.path("submissionId").asText()))
                    evidence.addObject().put("documentId", document.path("id").asText()).putNull("criterionId")
                            .putNull("from").putNull("to").put("result", "dat").putNull("reason");
                body.putArray("eligiblePeriods").addObject().put("from", "2026-09-01").put("to", "2027-01-31")
                        .put("evidence", "Khoảng hưởng của fixture, không thay đổi sau chốt nguồn");
                evaluation = call("POST", MANAGER + "/danh-gia", body, specialist, null).expect(201);
            }
            else {
                assertThat(latest).hasSize(1);
                assertThat(latest.getFirst().get("state")).isEqualTo("draft");
                evaluation = call("GET", MANAGER + "/danh-gia/" + latest.getFirst().get("id"), null, specialist, null).expect(200);
            }
            call("POST", MANAGER + "/danh-gia/" + evaluation.json().path("id").asText() + "/xac-nhan",
                    Map.of("reason", "Hoàn tất đối chiếu bằng API thật, tách khỏi phép đo hiệu năng"), specialist, evaluation.tag()).expect(200);
            additionallyConfirmed++;
        }
        String source = MANAGER + "/dot-xet/" + workingRound + "/dong-xet";
        var preflight = call("GET", source + "?semesterId=" + semesterId, null, specialist, null).expect(200);
        var locked = jdbc.queryForList("SELECT v.id FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? AND v.trang_thai=N'locked'", Long.class, workingRound);
        if (locked.isEmpty()) {
            assertThat(preflight.json().path("canSeal").asBoolean()).isTrue();
            call("POST", source, Map.of("semesterId", Long.toString(semesterId), "reason", "Đã đủ180 bản cứng"), specialist, preflight.tag()).expect(200);
            var draft = call("POST", MANAGER + "/quyet-dinh", JSON.createObjectNode().put("roundId", Long.toString(workingRound))
                    .put("code", load.path("profile").asText() + "-CONT-QD").put("type", "initial")
                    .putNull("number").putNull("date").putNull("issuingUnitId"), specialist, null).expect(201);
            var meeting = call("POST", MANAGER + "/phien-ban-quyet-dinh/" + draft.json().path("id").asText() + "/ket-luan-hop",
                    JSON.createObjectNode().put("minutesCode", load.path("profile").asText() + "-CONT-BB").putNull("reference")
                            .put("meetingAt", Instant.now().minusSeconds(30).toString()).put("place", "Hội đồng kiểm thử sau tải")
                            .put("reason", "Kiểm tiếp luồng nghiệp vụ, không tính vào số đo k6"), specialist, draft.tag()).expect(201);
            var decision = call("POST", MANAGER + "/phien-ban-quyet-dinh/" + meeting.json().path("id").asText() + "/xac-nhan",
                    Map.of("reason", "Chốt180 dòng đủ căn cứ"), specialist, meeting.tag()).expect(200);
            assertThat(decision.json().path("lines").path("totalElements").asInt()).isEqualTo(180);
        }
        else {
            assertThat(locked).hasSize(1);
            var decision=call("GET",MANAGER+"/phien-ban-quyet-dinh/"+locked.getFirst(),null,specialist,null).expect(200);
            assertThat(decision.json().path("lines").path("totalElements").asInt()).isEqualTo(180);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_danh_gia_dieu_kien WHERE dot_xet_id=? AND trang_thai_xu_ly=N'confirmed' AND la_ban_hien_hanh=1", Integer.class, workingRound)).isEqualTo(180);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? AND v.trang_thai=N'locked'",Integer.class,workingRound)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.luot_tai_tep", Long.class)).isEqualTo(filesBefore);
        assertThat(hash(loadDirectory.resolve("metrics.csv"))).isEqualTo(originalMetrics);
        Files.writeString(loadDirectory.resolve("recovery-results.json"), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(
                Map.of("state", "PASS", "scope", "FUNCTIONAL_CONTINUATION_ONLY", "roundId", workingRound,
                        "additionallyConfirmed", additionallyConfirmed, "confirmedHardcopy", 180, "councilLines", 180,
                        "signingRequests", 0, "performanceEvidenceUnchanged", true)));
    }

    private String hash(Path file) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
