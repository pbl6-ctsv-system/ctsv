package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.MghpTrainingSource;

/** Real Spring/Hibernate/AuthZ/SQL on the owner-approved clone. No CA, upload or sync calls. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = {pbl6.ctsv.CtsvApplication.class, SisApplicationHttpIT.Config.class},
        properties = {"spring.profiles.active=dev", "server.address=127.0.0.1", "server.ssl.enabled=false",
                "ctsv.mghp.applications.enabled=true", "ctsv.mghp.publication.worker.enabled=false"})
class SisApplicationHttpIT {
    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean DataSource sisTestSource() { return SisSourceTestDatabase.source(); }
    }

    @Autowired FoundationSyncReadPort gate;
    @Autowired MghpTrainingSource source;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired pbl6.ctsv.mghp.repository.intake.IntakeRepository intake;
    @Autowired pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository evaluations;
    @Autowired pbl6.ctsv.mghp.repository.decision.DecisionRepository decisions;
    @Autowired pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;
    @LocalServerPort int port;

    @Test void realProviderUsesCanonicalStudentProgramAndRequiresItsOwnTransactionGate() {
        var student = jdbc.queryForMap("SELECT TOP(1) id,chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE mssv=N'102210188'");
        long studentId = ((Number) student.get("id")).longValue();
        long semester = jdbc.queryForObject("SELECT TOP(1) hoc_ky_id FROM dbo.mghp_dot_xet ORDER BY id DESC", Long.class);
        var facts = new TransactionTemplate(manager).execute(status -> {
            var verified = gate.acquireVerifiedSnapshotGate(Set.of("students", "programs", "cohorts", "classes", "academic-results"));
            var observed = source.read(verified, studentId, semester).orElseThrow();
            assertThat(observed.program().id()).isEqualTo(((Number) student.get("chuong_trinh_hien_tai_id")).longValue());
            return verified;
        });
        assertThatThrownBy(() -> source.read(facts, studentId, semester)).isInstanceOf(IllegalStateException.class);
    }

    @Test void renamedEntityClassesKeepTheirDeclaredJpaQueryNames() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            training.openRead();
            var fixture=new SisSourceSqlGuardsIT.Fixture(jdbc);
            long application=fixture.application(fixture.studentId);
            String snapshot=json.valueToTree(training.capture(fixture.studentId,fixture.semesterId)).toString();
            long submission=fixture.submission(application,snapshot);
            assertThat(intake.versions(application)).singleElement().satisfies(row->{
                assertThat(row.id).isEqualTo(submission);
                assertThat(row.trainingSourceJson).isEqualTo(snapshot);
            });
            assertThat(intake.versions(-1)).isEmpty();
            assertThat(intake.children(pbl6.ctsv.mghp.entity.intake.IntakeDocument.class,"versionId",-1,"id")).isEmpty();
            assertThat(evaluations.children(pbl6.ctsv.mghp.entity.evaluation.EligibilityCriterion.class,-1)).isEmpty();
            assertThat(decisions.children(pbl6.ctsv.mghp.entity.decision.DecisionLine.class,"versionId",-1)).isEmpty();
            assertThat(decisions.pageChildren(pbl6.ctsv.mghp.entity.decision.DecisionCandidate.class,"versionId",-1,0,20)).isEmpty();
            assertThat(decisions.countChildren(pbl6.ctsv.mghp.entity.decision.DecisionCandidate.class,"versionId",-1)).isZero();
        });
    }

    @Test void studentGetsSisContextWithNoProcessAndCannotOpenManagementApi() throws Exception {
        int processesBefore = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.qua_trinh_theo_hoc", Integer.class);
        long round = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.mghp_dot_xet WHERE trang_thai=N'open' ORDER BY id DESC", Long.class);
        String token = login("102220051", "102220051");
        var response = request("GET", "/api/ctsv/mghp/ca-nhan/toi/ngu-canh-ke-khai?dot_xet_id=" + round, token, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("sourceMode").asText()).isEqualTo("sis");
        assertThat(body.path("sourceReference").asText()).hasSize(64);
        assertThat(body.path("studyProcesses").isEmpty()).isTrue();
        assertThat(body.path("trainingSource").path("studentId").isTextual()).isTrue();
        assertThat(body.path("trainingSource").path("program").path("id").isTextual()).isTrue();
        var forbidden = request("GET", "/api/ctsv/mghp/quan-ly/ho-so?stage=online", token, null);
        assertThat(forbidden.statusCode()).as(forbidden.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.qua_trinh_theo_hoc", Integer.class)).isEqualTo(processesBefore);
    }

    @Test void studentCannotInjectProgramOrSnapshotIntoTheSubmission() throws Exception {
        String token = login("102220051", "102220051");
        var response = request("POST", "/api/ctsv/mghp/ca-nhan/ho-so", token,
                Map.of("operationId", java.util.UUID.randomUUID().toString(), "programId", "99999", "trainingSource", Map.of("studentId", "1")));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(json.readTree(response.body()).path("code").asText()).isEqualTo("VALIDATION_ERROR");
    }

    @Test void twoConcurrentProgramGrantsCannotRecognizeTwoPrograms() throws Exception {
        String prefix = "SIS-CONCURRENT-" + java.util.UUID.randomUUID();
        long student = jdbc.queryForObject("SET NOCOUNT ON; INSERT dbo.sinh_vien(mssv,ho_ten) VALUES(?,N'Sinh viên kiểm đồng thời SIS'); SELECT CAST(SCOPE_IDENTITY() AS bigint)", Long.class, prefix);
        var programs = jdbc.queryForList("SELECT TOP(2) id FROM dbo.chuong_trinh_dao_tao ORDER BY id", Long.class);
        long policy = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.mghp_chinh_sach ORDER BY id", Long.class);
        var start = new java.util.concurrent.CountDownLatch(1);
        var results = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (long program : programs) results.add(pool.submit(() -> {
                start.await();
                try {
                    new TransactionTemplate(manager).executeWithoutResult(status -> {
                        training.requireProgram(student, program);
                        jdbc.update("INSERT dbo.mghp_quyen_huong(ma_quyen_huong,sinh_vien_id,chinh_sach_id,ma_pham_vi,chuong_trinh_dao_tao_id) VALUES(?,?,?,N'SIS_TEST',?)",
                                prefix + "-" + program, student, policy, program);
                    });
                    return true;
                }
                catch (pbl6.ctsv.mghp.HandlerException.IntakeProblem conflict) {
                    assertThat(conflict.getMessage()).isEqualTo("BENEFIT_PROGRAM_CONFLICT");
                    return false;
                }
            }));
            start.countDown();
            var outcomes = new java.util.ArrayList<Boolean>();
            for (var result : results) outcomes.add(result.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertThat(outcomes).containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyen_huong WHERE ma_quyen_huong LIKE ?", Integer.class, prefix + "%")).isEqualTo(1);
        }
        // An accepted entitlement is immutable. Keep this explicitly named clone-only fixture as evidence.
    }

    private String login(String username, String password) throws Exception {
        var reply = request("POST", "/api/xac-thuc/dang-nhap", null, Map.of("username", username, "password", password));
        assertThat(reply.statusCode()).as("Login status (body intentionally omitted)").isEqualTo(200);
        return json.readTree(reply.body()).path("accessToken").asText();
    }

    private HttpResponse<String> request(String method, String path, String token, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", "https://127.0.0.1:5173").header("X-CSRF-Protection", "1");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        try (var client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
