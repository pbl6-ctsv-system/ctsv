package pbl6.ctsv.drl.form;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlFormWebFixture;
import pbl6.ctsv.drl.fixture.DrlReferenceSqlFixture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.CtsvApplication;
import pbl6.ctsv.drl.form.DrlFormReader;
import pbl6.ctsv.drl.form.DrlFormService;
import pbl6.ctsv.drl.web.DrlFormController;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.PATH;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Verified template export, Foundation permission resolution and SQL Server. Only the request identity is supplied. */
@SpringBootTest(classes = CtsvApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.config.location=classpath:/application.properties",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "spring.flyway.enabled=false", "ctsv.foundation.enabled=true", "ctsv.auth.enabled=false",
        "ctsv.auth.origins[0]=https://ctsv.test", "ctsv.sync.enabled=false", "foundation.resources.enabled=false",
        "ctsv.sync.authoritative-source-code=DRL-FORM-IT"
})
@ActiveProfiles("drl-form-it")
@Import(DrlReferenceSqlFixture.ReaderTestDependencies.class)
@Tag("drl-sql")
class DrlReferenceFormIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired JpaTransactionManager transactions;
    @Autowired FoundationAuthzPort access;
    @Autowired ObjectMapper json;

    @Test
    void roundTripsVerifiedTemplateAndRejectsReplayAfterAnExplicitManagementDeny() throws Exception {
        byte[] payload = exportReference();
        var service = new DrlFormService(access, jdbc, transactions, new DrlFormReader(jdbc));
        String key = UUID.randomUUID().toString();
        long actor;
        String id;
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten, dang_hoat_dong) VALUES (N'DRL102 JSON',1)");
            long staff = insert(jdbc, "INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?,?)",
                    UUID.randomUUID().toString(), actor);
            var mvc = MockMvcBuilders.standaloneSetup(new DrlFormController(service, access))
                    .setControllerAdvice(new DrlProblemAdvice())
                    .defaultRequest(get("/").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE,
                            new UserIdentity(actor, null, staff))).build();
            long grant = insert(jdbc, """
                    INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he, bao_gom_don_vi_con,
                        hieu_luc_tu, nguoi_cap_quyen_id, la_grant_chuan)
                    SELECT ?, id, N'DRL', 0, DATEADD(second,-60,SYSDATETIMEOFFSET()), ?, 1
                    FROM dbo.vai_tro WHERE ma=N'cv_ctsv'
                    """, actor, actor);
            var created = mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", key).content(payload))
                    .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "false"))
                    .andExpect(jsonPath("$.formCode").value("RL2120")).andExpect(jsonPath("$.formVersion").value(1))
                    .andReturn().getResponse();
            id = json.readTree(created.getContentAsByteArray()).get("formVersionId").textValue();
            var detail = mvc.perform(get(PATH + "/" + id)).andExpect(status().isOk())
                    .andReturn().getResponse();
            assertTree(json.readTree(payload), (ObjectNode) json.readTree(detail.getContentAsByteArray()));
            mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", key).content(payload))
                    .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(jsonPath("$.formVersionId").value(id));

            assertThat(jdbc.update("""
                    INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                    SELECT ?, id, ? FROM dbo.quyen WHERE ma=N'drl.round.manage'
                    """, grant, actor)).isOne();
            assertThat(access.checkManagement(actor, DRL, "drl.round.read").allowed()).isTrue();
            mvc.perform(get(PATH)).andExpect(status().isForbidden());
            mvc.perform(get(PATH + "/" + id)).andExpect(status().isForbidden());
            mvc.perform(post(PATH + "/" + id + "/phien-ban").contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", key).content(DrlFormFixture.derivePayload()))
                    .andExpect(status().isForbidden());
            mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", key).content(payload))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"));
        } finally {
            transactions.rollback(tx);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE ID=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE id=?", Integer.class, actor)).isZero();
    }

    private static byte[] exportReference() throws Exception {
        var process = new ProcessBuilder("pwsh", "-NoProfile", "-NonInteractive", "-File",
                "tools/dev/drl/Drl.Forms.ps1", "-Action", "Export").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var output = process.getInputStream()) {
            byte[] payload = output.readAllBytes();
            assertThat(process.waitFor()).isZero();
            return payload;
        } finally {
            process.destroy();
        }
    }

    private static void assertTree(JsonNode expected, ObjectNode detail) {
        assertThat(detail.get("baseFormVersion").isNull()).isTrue();
        detail.remove(List.of("formVersionId", "baseFormVersionId", "baseFormVersion", "formVersion", "allowedActions"));
        assertThat(detail.path("groups").size()).isEqualTo(5);
        assertThat(detail.path("ratingThresholds").size()).isEqualTo(6);
        int rows = 0;
        for (JsonNode group : detail.path("groups")) {
            ((ObjectNode) group).remove("groupId");
            var codes = new HashMap<String, String>();
            for (JsonNode row : group.path("criteria")) {
                String id = ((ObjectNode) row).remove("criterionId").textValue();
                assertThat(id).matches("[1-9][0-9]*");
                assertThat(codes.put(id, row.get("criterionCode").textValue())).isNull();
                rows++;
            }
            for (JsonNode row : group.path("criteria")) {
                var criterion = (ObjectNode) row;
                var parent = criterion.remove("parentCriterionId");
                if (parent.isNull()) {
                    criterion.putNull("parentCriterionCode");
                } else {
                    assertThat(codes).containsKey(parent.textValue());
                    criterion.put("parentCriterionCode", codes.get(parent.textValue()));
                }
            }
        }
        assertThat(rows).isEqualTo(52);
        assertThat(detail).isEqualTo(expected);
    }
}
