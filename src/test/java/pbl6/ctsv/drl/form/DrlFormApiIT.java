package pbl6.ctsv.drl.form;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlFormWebFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.createPayload;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.derivePayload;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.newCode;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.PATH;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

@Tag("drl-sql")
class DrlFormApiIT {
    private static final FoundationAuthzPort ACCESS = mock(FoundationAuthzPort.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static AnnotationConfigWebApplicationContext context;
    private static JdbcTemplate jdbc;
    private static MockMvc mvc;
    private static PlatformTransactionManager transactions;

    @BeforeAll
    static void start() throws Exception {
        context = DrlFormWebFixture.webContext(DrlTestDatabase.migrateFresh(), ACCESS);
        jdbc = context.getBean(JdbcTemplate.class);
        transactions = context.getBean(PlatformTransactionManager.class);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterAll
    static void close() {
        if (context != null) {
            context.close();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void refusesAnUnsupportedResponseFormatBeforeWritingAnything(boolean derive) throws Exception {
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            long actor = actor();
            String code = newCode();
            String path = derive ? PATH + "/" + DrlFormFixture.call(jdbc, null, createPayload(code)).id() + "/phien-ban" : PATH;
            mvc.perform(as(actor, post(path).contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_PLAIN)
                            .header("Idempotency-Key", UUID.randomUUID()).content(derive ? derivePayload() : createPayload(code))))
                    .andExpect(status().isNotAcceptable());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE MaBieuMau=?",
                    Integer.class, code)).isEqualTo(derive ? 1 : 0);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?",
                    Integer.class, actor)).isZero();
        } finally {
            transactions.rollback(tx);
        }
    }

    @Test
    void commitsOnceThenReplaysOnlyForTheAuthorizedActorAndSameSource() throws Exception {
        // Independent HTTP transactions must observe the committed tree, its receipt and its audit.
        long actor = actor();
        String code = newCode();
        String body = createPayload(code);
        UUID key = UUID.randomUUID();
        JsonNode created = created(write(actor, PATH, key, body), false);
        String id = created.path("formVersionId").textValue();
        assertThat(created.path("baseFormVersionId").isNull()).isTrue();
        assertThat(created.path("formCode").textValue()).isEqualTo(code);
        assertThat(created.path("formVersion").asInt()).isOne();
        var normalized = JSON.readTree(body.replace("\"7.2\"", "\"07.2\"").replace("\"10\"", "\"10.0\""));
        var reordered = JSON.createObjectNode();
        normalized.properties().stream().toList().reversed().forEach(e -> reordered.set(e.getKey(), e.getValue()));
        String replay = reordered.toString().replace("\"maxScore\":null,", "");
        assertThat(created(write(actor, PATH, key, replay), true)).isEqualTo(created);

        var detail = mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isOk())
                .andExpect(header().doesNotExist("ETag")).andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.formVersionId").value(id)).andExpect(jsonPath("$.maxScore").value("10.0"))
                .andExpect(jsonPath("$.baseFormVersion").value(nullValue()))
                .andExpect(jsonPath("$.allowedActions").value(contains("adjust")))
                .andExpect(jsonPath("$.groups[0].maxScore").value("10.0"))
                .andExpect(jsonPath("$.groups[0].criteria[0].maxScore").value(nullValue()))
                .andExpect(jsonPath("$.groups[0].criteria[1].maxScore").value("7.2"))
                .andExpect(jsonPath("$.groups[0].criteria[3].maxScore").value("0.0"))
                .andExpect(jsonPath("$.ratingThresholds[1].minScore").value("8.1"));
        JsonNode rows = json(detail).path("groups").get(0).path("criteria");
        assertThat(rows.get(0).get("parentCriterionId")).isEqualTo(rows.get(3).get("criterionId"));
        assertThat(rows.get(3).get("criterionId").isTextual()).isTrue();

        write(actor, PATH, key, body.replace("7.2", "7.3")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        write(actor, PATH, UUID.randomUUID(), body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_FORM_CODE_EXISTS"));

        String path = PATH + "/" + id + "/phien-ban";
        JsonNode derived = created(write(actor, path, key, derivePayload()), false);
        String newId = derived.get("formVersionId").textValue();
        assertThat(newId).isNotEqualTo(id);
        assertThat(derived.get("formVersion").asInt()).isEqualTo(2);
        assertThat(derived.get("baseFormVersionId").textValue()).isEqualTo(id);
        assertThat(created(write(actor, path, key, derivePayload()), true)).isEqualTo(derived);
        write(actor, PATH + "/" + newId + "/phien-ban", key, derivePayload()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));

        mvc.perform(as(actor, get(PATH).param("keyword", "  diem ren luyen  ").param("formCode", code)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].formCode").value(code));
        mvc.perform(as(actor, get(PATH).param("keyword", code.substring(1).toLowerCase(Locale.ROOT)).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].formVersion").value(2));
        mvc.perform(as(actor, get(PATH).param("formCode", code).param("keyword", "%")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(as(actor, get(PATH).param("formCode", code.toLowerCase(Locale.ROOT)).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].maxScore").value("10.0"))
                .andExpect(jsonPath("$.items[0].formVersionId").value(newId))
                .andExpect(jsonPath("$.items[0].baseFormVersionId").value(id))
                .andExpect(jsonPath("$.items[0].baseFormVersion").value(1))
                .andExpect(jsonPath("$.items[0].allowedActions").value(contains("adjust")))
                .andExpect(jsonPath("$.allowedActions").value(contains("create")))
                .andExpect(jsonPath("$.page.number").value(0)).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2)).andExpect(jsonPath("$.meta.moduleCode").value("DRL"))
                .andExpect(jsonPath("$.meta.scope").value("QUAN_LY"));
        mvc.perform(as(actor, get(PATH).param("formCode", code).param("page", "2").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(as(actor, get(PATH + "/" + newId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.baseFormVersionId").value(id))
                .andExpect(jsonPath("$.baseFormVersion").value(1));
        mvc.perform(as(actor, get(PATH))).andExpect(status().isOk()).andExpect(jsonPath("$.page.size").value(20));

        when(ACCESS.checkManagement(actor, DRL, "drl.round.manage"))
                .thenAnswer(call -> TransactionSynchronizationManager.isActualTransactionActive()
                        ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED)
                        : AuthorizationDecision.allow());
        write(actor, PATH, key, body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(header().doesNotExist("Location"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?",
                Integer.class, actor)).isEqualTo(2);
        assertThat(jdbc.queryForList("""
                SELECT doi_tuong_id FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? AND loai_doi_tuong=N'RLBieuMau'
                ORDER BY id
                """, String.class, actor)).containsExactly(id, newId);
        assertThat(jdbc.queryForObject("""
                SELECT d.chuoi_moi FROM dbo.chi_tiet_nhat_ky_thao_tac d JOIN dbo.nhat_ky_thao_tac n ON n.id=d.nhat_ky_id
                WHERE n.nguoi_dung_id=? AND n.doi_tuong_id=? AND d.ten_truong=N'PhienBanGocID'
                """, String.class, actor, newId)).isEqualTo(id);

        when(ACCESS.checkManagement(actor, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isForbidden());
        write(actor, PATH, key, body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"));
        when(ACCESS.checkManagement(actor, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.allow(),
                        AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        write(actor, PATH, key, body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(header().doesNotExist("Location"));
        var otherTx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            long other = actor();
            write(other, PATH, key, body).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_FORM_CODE_EXISTS"));
        } finally {
            transactions.rollback(otherTx);
        }
    }

    @Test
    @Timeout(30)
    void replayDoesNotReturnAReceiptWhenManagementIsRevokedWaitingForTheReceipt() throws Exception {
        long actor = actor();
        UUID key = UUID.randomUUID();
        String body = createPayload(newCode());
        created(write(actor, PATH, key, body), false);
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(actor, DRL, "drl.round.manage"))
                .thenAnswer(call -> revoked.get()
                        ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED)
                        : AuthorizationDecision.allow());

        try (var worker = Executors.newSingleThreadExecutor()) {
            var tx = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                // A matching app lock fails fast. Hold the committed receipt itself to exercise a real SQL wait.
                jdbc.queryForObject("""
                        SELECT BieuMauID FROM dbo.RLBieuMauBienNhan WITH (XLOCK, HOLDLOCK)
                        WHERE NguoiDungID = ? AND MaChongTrung = ?
                        """, Long.class, actor, key.toString());
                var waiting = worker.submit(() -> write(actor, PATH, key, body));
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(jdbc, waiting);
                revoked.set(true);
                transactions.commit(tx);
                waiting.get(5, TimeUnit.SECONDS).andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                        .andExpect(header().doesNotExist("Location"))
                        .andExpect(jsonPath("$.formVersionId").doesNotExist());
            } finally {
                if (!tx.isCompleted()) {
                    transactions.rollback(tx);
                }
            }
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?",
                Integer.class, actor)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, actor)).isOne();
    }

    @Test
    @Timeout(30)
    void rollsBackDerivationWhenManagementIsRevokedWhileWaitingForTheFormCode() throws Exception {
        String code = newCode();
        var tx = new TransactionTemplate(transactions);
        var base = tx.execute(status -> DrlFormFixture.call(jdbc, null, createPayload(code)));
        String path = PATH + "/" + base.id() + "/phien-ban";
        long actor = actor();
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(actor, DRL, "drl.round.manage"))
                .thenAnswer(call -> revoked.get()
                        ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED)
                        : AuthorizationDecision.allow());

        try (var worker = Executors.newSingleThreadExecutor()) {
            var waiting = tx.execute(status -> {
                DrlFormFixture.call(jdbc, base.id(), derivePayload());
                var response = worker.submit(() -> write(actor, path, UUID.randomUUID(), derivePayload()));
                // Query from the lock holder. The competing HTTP transaction must actually be waiting.
                await().pollInSameThread().atMost(5, TimeUnit.SECONDS).until(() -> jdbc.queryForObject("""
                        SELECT COUNT(*) FROM sys.dm_exec_requests
                        WHERE blocking_session_id = @@SPID AND database_id = DB_ID() AND wait_type LIKE 'LCK_M_%'
                        """, Integer.class) > 0);
                revoked.set(true);
                return response;
            });
            waiting.get(5, TimeUnit.SECONDS).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                    .andExpect(header().doesNotExist("Location"));
        }
        assertThat(jdbc.queryForList("SELECT SoPhienBan FROM dbo.RLBieuMau WHERE MaBieuMau=? ORDER BY SoPhienBan",
                Integer.class, code)).containsExactly(1, 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?",
                Integer.class, actor)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, actor)).isZero();
    }

    @Test
    void enforcesScorePrecisionAndRangeEvenWhenFormAndGroupTotalsMatch() throws Exception {
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            long actor = actor();
            String body = createPayload(newCode());
            write(actor, PATH, UUID.randomUUID(), body.replace("\"10\"", "\"1000\""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("maxScore"));
            for (String invalid : List.of("2.30", "2.35")) {
                write(actor, PATH, UUID.randomUUID(), body.replace("7.2", invalid))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("groups[0].criteria[2].maxScore"));
            }
            String valid = body.replace("\"10\"", "\"999.9\"").replace("7.2", "2.3");
            String id = created(write(actor, PATH, UUID.randomUUID(), valid), false).get("formVersionId").textValue();
            mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.maxScore").value("999.9"))
                    .andExpect(jsonPath("$.groups[0].maxScore").value("999.9"))
                    .andExpect(jsonPath("$.groups[0].criteria[1].maxScore").value("2.3"));
        } finally {
            transactions.rollback(tx);
        }
    }

    @Test
    void readsLegacyHundredthsExactlyButRejectsThemInADerivedForm() throws Exception {
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            long actor = actor();
            long id = DrlFormFixture.legacyFormWithCeiling(jdbc, "7.25");
            mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.maxScore").value("999.99"))
                    .andExpect(jsonPath("$.groups[0].maxScore").value("999.99"))
                    .andExpect(jsonPath("$.groups[0].criteria[0].maxScore").value("7.25"))
                    .andExpect(jsonPath("$.ratingThresholds[1].minScore").value("7.25"));

            write(actor, PATH + "/" + id + "/phien-ban", UUID.randomUUID(), derivePayload().replace("7.2", "7.25"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("groups[0].criteria[2].maxScore"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE PhienBanGocID=?",
                    Integer.class, id)).isZero();
        } finally {
            transactions.rollback(tx);
        }
    }

    @Test
    void neverPublishesARolledBackFormAndDoesNotCacheListOrMissingIds() throws Exception {
        String id;
        long actor;
        String code = newCode();
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            actor = actor();
            id = created(write(actor, PATH, UUID.randomUUID(), createPayload(code)), false).get("formVersionId").textValue();
            mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isOk());
        } finally {
            transactions.rollback(tx);
        }
        mvc.perform(as(actor, get(PATH + "/" + id))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        mvc.perform(as(actor, get(PATH).param("formCode", code))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0)).andExpect(jsonPath("$.items", hasSize(0)));
        write(actor, PATH + "/" + id + "/phien-ban", UUID.randomUUID(), derivePayload()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void usesSqlCollationAndReportsOriginalIndexesForCodesAndParentReferences() throws Exception {
        var tx = transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            long actor = actor();
            String body = createPayload(newCode());
            write(actor, PATH, UUID.randomUUID(), body.replace("\"TWO\"", "\"one\""))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("groups[0].criteria[3].criterionCode"));
            write(actor, PATH, UUID.randomUUID(), body.replace("\"parentCriterionCode\":\"ZERO\"",
                    "\"parentCriterionCode\":\"NOTE\"")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("DRL_GUIDANCE_PARENT_INVALID"))
                    .andExpect(jsonPath("$.errors[0].field").value("groups[0].criteria[0].parentCriterionCode"));
            String crossGroupBody = """
                    {"formCode":"%s","title":"Mẫu 2 nhóm","maxScore":"10","groups":[
                      {"displayOrder":1,"name":"Nhóm 1","maxScore":"5","criteria":[
                        {"criterionCode":"G1_SCORE","kind":"SCORING","displayOrder":1,"content":"Điểm 1","maxScore":"5"}
                      ]},
                      {"displayOrder":2,"name":"Nhóm 2","maxScore":"5","criteria":[
                        {"criterionCode":"G2_SCORE","kind":"SCORING","displayOrder":1,"content":"Điểm 2","maxScore":"5"},
                        {"criterionCode":"G2_NOTE","kind":"GUIDANCE","displayOrder":2,"content":"Hướng dẫn sai nhóm",
                         "maxScore":null,"parentCriterionCode":"G1_SCORE"}
                      ]}
                    ],"ratingThresholds":[{"minScore":"0","label":"Đạt"}]}
                    """.formatted(newCode());
            write(actor, PATH, UUID.randomUUID(), crossGroupBody).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("DRL_GUIDANCE_PARENT_INVALID"))
                    .andExpect(jsonPath("$.errors[0].field").value("groups[1].criteria[1].parentCriterionCode"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE NguoiDungID=?",
                    Integer.class, actor)).isZero();
            created(write(actor, PATH, UUID.randomUUID(), body.replace("\"parentCriterionCode\":\"ZERO\"",
                    "\"parentCriterionCode\":\"zero\"")), false);
        } finally {
            transactions.rollback(tx);
        }
    }

    private static long actor() {
        long id = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL102 form API test')");
        when(ACCESS.checkManagement(id, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        return id;
    }

    private static ResultActions write(long actor, String path, UUID key, String body) throws Exception {
        return mvc.perform(as(actor, post(path).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key.toString()).content(body)));
    }

    private static JsonNode created(ResultActions response, boolean replayed) throws Exception {
        response.andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", Boolean.toString(replayed)))
                .andExpect(jsonPath("$.formVersionId").isString());
        var receipt = json(response);
        response.andExpect(header().string("Location", PATH + "/" + receipt.get("formVersionId").asText()));
        return receipt;
    }

    private static JsonNode json(ResultActions response) throws Exception {
        return JSON.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }
}
