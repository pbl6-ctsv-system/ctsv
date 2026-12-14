package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.MvcResult;
import pbl6.ctsv.auth.AuthzAuthTestBridge;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateIdentityCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateIdentityCommand;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.BASE;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.RACE_REASON_PREFIX;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.assertCleanBaseline;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.bindVerifiedLogin;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.cleanupRaceRows;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createAuthAccount;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createLiveAdminServices;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertL1User;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.runConcurrent;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

/**
 * Real SQL Server V79 integration test covering all 6 L1A Identity & User Picker APIs (§5.4):
 * directory, unactivated Auth accounts (batch SQL + bounded scan), verified unbound profiles (BIN2 + fail-closed trustedSources),
 * 1-TX activation (POST /nguoi-dung), CAS identity update (PATCH /nguoi-dung/{id} + SELF_LOCKOUT/LAST_ADMIN),
 * live 3-layer actor check, and 2-connection races (different key conflict + same Idempotency-Key replay).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzIdentityAdminIT {

    private final ObjectMapper mapper = isoProblemMapper();
    private DataSource source;
    private long ctsvUserRoleId;

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        var jdbc = new JdbcTemplate(source);
        ctsvUserRoleId = jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class);
    }

    @Test
    void optionalEmailPreservesOmittedValueAndClearsOnlyExplicitNull() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            var admin = AuthzAdminItSupport.createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(),
                    "email-" + suffix, true, false, true);
            insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            String path = BASE + "/nguoi-dung";
            String legacy = "legacy." + suffix + "@example.org";
            insertL1User(jdbc, "Legacy address", "\t " + legacy + "\r\n", true);
            for (boolean explicit : List.of(false, true)) {
                var account = createAuthAccount(jdbc, ctsvUserRoleId, "em" + explicit + suffix, true, true);
                var body = mapper.createObjectNode().put("accountId", account.toString())
                        .put("fullName", "Synthetic user").put("reason", "Tao nguoi dung thu");
                body.putArray("profiles");
                body.put("email", legacy);
                ctx.mvc().perform(post(path).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));
                body.remove("email");
                if (explicit) {
                    body.putNull("email");
                }
                var created = ctx.mvc().perform(post(path)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                        .andExpect(status().isCreated()).andExpect(jsonPath("$.email").doesNotExist())
                        .andReturn().getResponse();
                long user = mapper.readTree(created.getContentAsByteArray()).get("userId").asLong();
                String tag = created.getHeader(HttpHeaders.ETAG);
                ctx.mvc().perform(patch(path + "/" + user).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.createObjectNode().put("email", legacy)
                                        .put("reason", "Kiem tra email cu").toString()))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));
                String address = "test." + suffix + "@example.org";
                for (String change : List.of("\"email\":\"" + address + "\"", "\"fullName\":\"Updated user\"", "\"email\":null")) {
                    var updated = ctx.mvc().perform(patch(path + "/" + user)
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                    .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                                    .content("{" + change + ",\"reason\":\"Cap nhat dia chi lien he\"}"))
                            .andExpect(status().isOk()).andReturn().getResponse();
                    String expected = change.endsWith(":null") ? null : address;
                    assertThat(jdbc.queryForObject("SELECT dia_chi_email FROM dbo.nguoi_dung WHERE id=?", String.class, user))
                            .isEqualTo(expected);
                    assertThat(updated.getHeader(HttpHeaders.ETAG)).isNotBlank().isNotEqualTo(tag);
                    tag = updated.getHeader(HttpHeaders.ETAG);
                }
            }
        });
    }

    @Test
    void l1aIdentityDirectoryPickerActivationCasUpdateAndTrustedSourceFailClosed() throws Exception {
        var verifyJdbc = new JdbcTemplate(source);

        withSavepointRollback(source, mapper, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            long daotaoSourceId = ensureExternalSystem(jdbc, "DAOTAO");
            long untrustedSourceId = ensureExternalSystem(jdbc, "UNTRUSTED_" + suffix);

            // Admin actor (sole indefinite admin_ctsv) + second finite admin_ctsv (for LAST_ADMIN_PROTECTED test)
            UUID adminAccId = createAuthAccount(jdbc, ctsvUserRoleId, "l1admin." + suffix, true, true);
            long adminUserId = insertL1User(jdbc, "Quan tri L1", "l1admin." + suffix + "@dut.udn.vn", true);
            bindVerifiedLogin(jdbc, adminUserId, ctx.issuer(), adminAccId);
            long adminGrantId = insertCanonicalGrant(jdbc, adminUserId, "admin_ctsv", "CTSV");

            UUID finiteAdminAccId = createAuthAccount(jdbc, ctsvUserRoleId, "l1fin." + suffix, true, true);
            long finiteAdminUserId = insertL1User(jdbc, "Quan tri huu han", "l1fin." + suffix + "@dut.udn.vn", true);
            bindVerifiedLogin(jdbc, finiteAdminUserId, ctx.issuer(), finiteAdminAccId);
            Instant now = dbUtcNow(jdbc);
            insertCanonicalGrant(jdbc, finiteAdminUserId, "admin_ctsv", "CTSV", now.plus(3, ChronoUnit.DAYS));

            ctx.setActor(adminUserId, adminAccId, "l1admin." + suffix, null);

            // Eligible unactivated Auth accounts + untrusted source link to verify allowlist filtering
            UUID targetAccId = createAuthAccount(jdbc, ctsvUserRoleId, "pick_" + suffix + "_ok", true, true);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "CB-EXT-" + suffix);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "student", "SV-EXT-" + suffix);
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "UNTRUSTED_" + suffix, "staff", "CB-UNTRUSTED-" + suffix);

            UUID secondAccId = createAuthAccount(jdbc, ctsvUserRoleId, "pick_" + suffix + "_second", true, true);
            UUID disabledAccId = createAuthAccount(jdbc, ctsvUserRoleId, "pick_" + suffix + "_off", false, true);
            UUID noGateAccId = createAuthAccount(jdbc, ctsvUserRoleId, "pick_" + suffix + "_nogate", true, false);

            long linkedStaffId = insertUnboundStaff(jdbc, daotaoSourceId, "CB-EXT-" + suffix, "CB" + suffix, "Tran Can Bo");
            long wrongCaseStaffId = insertUnboundStaff(jdbc, daotaoSourceId, "cb-case-" + suffix, "CBW" + suffix, "Can Bo Sai Hoa Thuong");
            long linkedStudentId = insertUnboundStudent(jdbc, daotaoSourceId, "SV-EXT-" + suffix, "SV" + suffix, "Tran Sinh Vien");
            long unlinkedStaffId = insertUnboundStaff(jdbc, daotaoSourceId, "CB-OTHER-" + suffix, "CBX" + suffix, "Can Bo Khac");
            long unlinkedStudentId = insertUnboundStudent(jdbc, daotaoSourceId, "SV-OTHER-" + suffix, "SVX" + suffix, "Sinh Vien Khac");
            insertUnboundStaff(jdbc, untrustedSourceId, "CB-UNTRUSTED-" + suffix, "CBU" + suffix, "Nguon Khong Tin Cay");

            // 0. Verify AuthService fail-closed when trustedSources is empty & filters untrusted sources
            assertThat(ctx.auth().readPort().findVerifiedProfileLinksInCurrentTx(targetAccId))
                    .extracting(l -> l.sourceSystem() + ":" + l.sourceId())
                    .containsExactlyInAnyOrder("DAOTAO:CB-EXT-" + suffix, "DAOTAO:SV-EXT-" + suffix);
            var emptySourcesAuth = AuthzAuthTestBridge.create(
                    jdbc, new DataSourceTransactionManager(jdbc.getDataSource()), () -> null, Set.of());
            assertThat(emptySourcesAuth.readPort().findVerifiedProfileLinksInCurrentTx(targetAccId)).isEmpty();

            // 1. GET /tai-khoan-chua-kich-hoat: excludes bound accounts, returns hasNext, never exposes hash/RBAC, bounds page
            MvcResult unactRes = ctx.mvc().perform(get(BASE + "/tai-khoan-chua-kich-hoat?keyword=pick_" + suffix + "_&page=0&size=2")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.page.hasNext").value(true))
                    .andExpect(jsonPath("$.items[*].accountId", not(hasItem(adminAccId.toString()))))
                    .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist())
                    .andExpect(jsonPath("$.items[0].matKhauHash").doesNotExist())
                    .andExpect(jsonPath("$.items[0].roles").doesNotExist())
                    .andReturn();
            assertThat(unactRes.getResponse().getContentAsString()).doesNotContain("$argon2id$");

            ctx.mvc().perform(get(BASE + "/tai-khoan-chua-kich-hoat?keyword=" + targetAccId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].accountId").value(targetAccId.toString()))
                    .andExpect(jsonPath("$.items[0].verifiedProfileLinks", hasSize(2)))
                    .andExpect(jsonPath("$.page.hasNext").value(false));
            ctx.mvc().perform(get(BASE + "/tai-khoan-chua-kich-hoat?keyword=" + adminAccId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)));

            ctx.mvc().perform(get(BASE + "/tai-khoan-chua-kich-hoat?page=999")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            // Short-circuit when page * size >= MAX_UNACTIVATED_SCAN_ROWS (20_000) returns empty immediately
            ctx.mvc().perform(get(BASE + "/tai-khoan-chua-kich-hoat?page=200&size=100")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(jsonPath("$.page.hasNext").value(false));

            // 2. GET /ho-so-chua-gan: ONLY verified DAOTAO LienKetHoSo with exact BIN2 case (excludes unlinked, wrong-case, & untrusted!)
            insertVerifiedProfileLink(jdbc, adminAccId, targetAccId, "DAOTAO", "staff", "CB-CASE-" + suffix);
            ctx.mvc().perform(get(BASE + "/ho-so-chua-gan?accountId=" + targetAccId + "&profileType=staff")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].profileId").value(Long.toString(linkedStaffId)))
                    .andExpect(jsonPath("$.items[0].sourceSystem").value("DAOTAO"))
                    .andExpect(jsonPath("$.items[0].sourceId").value("CB-EXT-" + suffix));

            // Wrong-case provenance profile ('cb-case-' vs 'CB-CASE-') must be rejected by POST /nguoi-dung under BIN2 rules
            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "accountId": "%s",
                                      "fullName": "Sai Hoa Thuong",
                                      "email": "wrongcase.%s@dut.udn.vn",
                                      "profiles": [{"profileType": "staff", "profileId": "%d"}],
                                      "reason": "Thu gan ho so khac chu hoa thuong BIN2"
                                    }
                                    """.formatted(targetAccId, suffix, wrongCaseStaffId)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            ctx.mvc().perform(get(BASE + "/ho-so-chua-gan?accountId=" + targetAccId + "&profileType=student")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].profileId").value(Long.toString(linkedStudentId)));

            // 3. POST /nguoi-dung rejections: disabled Auth, missing ctsv.access, bad email, unlinked profile
            for (UUID blockedAcc : List.of(disabledAccId, noGateAccId)) {
                ctx.mvc().perform(post(BASE + "/nguoi-dung")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "accountId": "%s",
                                          "fullName": "Tai khoan bi chan",
                                          "email": "blocked.%s@dut.udn.vn",
                                          "profiles": [],
                                          "reason": "Thu kich hoat tai khoan khong du dieu kien"
                                        }
                                        """.formatted(blockedAcc, suffix)))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("TARGET_ACCOUNT_DISABLED"));
            }

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "accountId": "%s",
                                      "fullName": "Email Sai",
                                      "email": "not-an-email",
                                      "profiles": [],
                                      "reason": "Thu gui email khong dung chuan CA_DUT"
                                    }
                                    """.formatted(targetAccId)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "accountId": "%s",
                                      "fullName": "Tran Can Bo",
                                      "email": "target.%s@dut.udn.vn",
                                      "profiles": [{"profileType": "staff", "profileId": "%d"}],
                                      "reason": "Thu gan ho so khong khop LienKetHoSo"
                                    }
                                    """.formatted(targetAccId, suffix, unlinkedStaffId)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            // 4. Valid POST /nguoi-dung: 1-TX activation + replay + mismatch + already-activated + duplicate email
            String activateKey = UUID.randomUUID().toString();
            String activateBody = """
                    {
                      "accountId": "%s",
                      "fullName": "  Tran Can Bo  ",
                      "email": "Target.%s@DUT.UDN.VN",
                      "profiles": [{"profileType": "staff", "profileId": "%d"}],
                      "reason": "Kich hoat L1A cho can bo moi"
                    }
                    """.formatted(targetAccId, suffix, linkedStaffId);

            MvcResult createRes = ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", activateKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(activateBody))
                    .andExpect(status().isCreated())
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andExpect(header().string(HttpHeaders.LOCATION, containsString(BASE + "/nguoi-dung/")))
                    .andExpect(header().string("Idempotency-Replayed", "false"))
                    .andExpect(jsonPath("$.fullName").value("Tran Can Bo"))
                    .andExpect(jsonPath("$.email").value("target." + suffix + "@dut.udn.vn"))
                    .andExpect(jsonPath("$.active").value(true))
                    .andExpect(jsonPath("$.staffId").value(Long.toString(linkedStaffId)))
                    .andExpect(jsonPath("$.studentId").value(nullValue()))
                    .andExpect(jsonPath("$.accountIds", contains(targetAccId.toString())))
                    .andExpect(jsonPath("$.authzVersion").value(0))
                    .andReturn();

            JsonNode createdJson = mapper.readTree(createRes.getResponse().getContentAsString());
            String newUserId = createdJson.get("userId").asText();
            String etag0 = createRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", activateKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(activateBody))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(header().string(HttpHeaders.ETAG, etag0))
                    .andExpect(jsonPath("$.userId").value(newUserId));

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", activateKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(activateBody.replace("can bo moi", "can bo khac")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(activateBody.replace("Target.", "Other.")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            ctx.mvc().perform(post(BASE + "/nguoi-dung")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "accountId": "%s",
                                      "fullName": "Nguoi thu hai",
                                      "email": "target.%s@dut.udn.vn",
                                      "profiles": [],
                                      "reason": "Thu trung email voi nguoi da ton tai"
                                    }
                                    """.formatted(secondAccId, suffix)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            // 5. GET /nguoi-dung (batch binding load, literal LIKE) & GET /nguoi-dung/{userId}
            ctx.mvc().perform(get(BASE + "/nguoi-dung?keyword=target." + suffix + "&active=true&profileType=staff")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].userId").value(newUserId))
                    .andExpect(jsonPath("$.items[0].etag").value(etag0));

            ctx.mvc().perform(get(BASE + "/nguoi-dung?keyword=%25")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)));

            ctx.mvc().perform(get(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, etag0));

            ctx.mvc().perform(get(BASE + "/nguoi-dung/999999999")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

            // 6. PATCH /nguoi-dung/{userId}: reject unlinked student & duplicate email (409), then valid attach + edit (CAS 0->1)
            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag0)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "profiles": [{"profileType": "student", "profileId": "%d"}],
                                      "reason": "Thu gan sinh vien khong co trong LienKetHoSo"
                                    }
                                    """.formatted(unlinkedStudentId)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag0)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "email": "l1admin.%s@dut.udn.vn",
                                      "reason": "Thu doi email trung voi quan tri vien khac"
                                    }
                                    """.formatted(suffix)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));

            MvcResult patchRes = ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag0)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "fullName": "Tran Can Bo Updated",
                                      "email": "UPDATED.%s@DUT.UDN.VN",
                                      "profiles": [{"profileType": "student", "profileId": "%d"}],
                                      "reason": "Bo sung ho so sinh vien lan dau va cap nhat email"
                                    }
                                    """.formatted(suffix, linkedStudentId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fullName").value("Tran Can Bo Updated"))
                    .andExpect(jsonPath("$.email").value("updated." + suffix + "@dut.udn.vn"))
                    .andExpect(jsonPath("$.staffId").value(Long.toString(linkedStaffId)))
                    .andExpect(jsonPath("$.studentId").value(Long.toString(linkedStudentId)))
                    .andExpect(jsonPath("$.authzVersion").value(1))
                    .andReturn();
            String etag1 = patchRes.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(etag1).isNotEqualTo(etag0);

            // True no-op PATCH must NOT bump authz_version or write a duplicate IDENTITY_UPDATE audit row
            long auditBeforeNoop = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE target_type = N'IDENTITY' AND target_id = ?",
                    Long.class, newUserId);
            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "fullName": "Tran Can Bo Updated",
                                      "email": "updated.%s@dut.udn.vn",
                                      "active": true,
                                      "profiles": [{"profileType": "staff", "profileId": "%d"}],
                                      "reason": "Gui lai dung trang thai hien tai khong doi gi"
                                    }
                                    """.formatted(suffix, linkedStaffId)))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, etag1))
                    .andExpect(jsonPath("$.authzVersion").value(1));
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE target_type = N'IDENTITY' AND target_id = ?",
                    Long.class, newUserId)).isEqualTo(auditBeforeNoop);

            var snapshots = jdbc.queryForList("""
                    SELECT CONCAT(before_snapshot, after_snapshot) FROM dbo.nhat_ky_phan_quyen
                    WHERE target_type = N'IDENTITY' AND target_id = ?
                    """, String.class, newUserId);
            assertThat(snapshots).hasSize(2).allSatisfy(snapshot -> assertThat(snapshot)
                    .contains("<REDACTED>", "authzVersion")
                    .doesNotContain("Tran Can Bo", "@dut.udn.vn", targetAccId.toString()));

            // Legacy immutable entries must also be safe on the wire.
            String legacy = "{\"email\":\"legacy@example.org\",\"fullName\":\"Legacy PII\",\"accountIds\":[\"old-id\"]}";
            jdbc.update("""
                    INSERT dbo.nhat_ky_phan_quyen(actor_user_id,target_type,target_id,action,
                        before_snapshot,after_snapshot,reason,correlation_id,created_at)
                    VALUES (?,N'IDENTITY',?,N'IDENTITY_UPDATE',?,?,N'Synthetic legacy audit',NEWID(),SYSUTCDATETIME())
                    """, adminUserId, newUserId, legacy, legacy);
            var audit = ctx.mvc().perform(get(BASE + "/nhat-ky?targetType=IDENTITY&targetId=" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(3)))
                    .andReturn().getResponse().getContentAsString();
            assertThat(audit).contains("<REDACTED>", "authzVersion")
                    .doesNotContain("legacy@example.org", "Legacy PII", "old-id", "Tran Can Bo", targetAccId.toString());

            // Stale ETag -> 412; detach / replace -> 400
            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag0)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"Stale\",\"reason\":\"Thu ghi bang ETag cu\"}"))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));

            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"profiles\":[],\"reason\":\"Thu go ho so da gan\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "profiles": [{"profileType": "staff", "profileId": "%d"}],
                                      "reason": "Thu thay doi ho so can bo da gan"
                                    }
                                    """.formatted(unlinkedStaffId)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            // 7. Admin protection on PATCH /nguoi-dung/{adminId} active=false:
            //    (a) self -> 409 SELF_LOCKOUT_FORBIDDEN; (b) finiteAdmin targeting sole indefinite admin -> 409 LAST_ADMIN_PROTECTED
            MvcResult adminGetRes = ctx.mvc().perform(get(BASE + "/nguoi-dung/" + adminUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            String adminEtag = adminGetRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + adminUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Thu tu vo hieu hoa tai khoan admin\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));

            ctx.setActor(finiteAdminUserId, finiteAdminAccId, "l1fin." + suffix, null);
            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + adminUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Admin huu han thu khoa admin vo thoi han duy nhat\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("LAST_ADMIN_PROTECTED"));

            ctx.setActor(adminUserId, adminAccId, "l1admin." + suffix, null);
            ctx.mvc().perform(get(BASE + "/nguoi-dung/" + adminUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(true));

            // Disable normal user -> 200 OK
            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + newUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etag1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Khoa tam thoi tai khoan thu nghiem\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.authzVersion").value(2));

            // Legacy user with ho_ten IS NULL: PATCH active=false omitting fullName -> 200 OK without NPE
            long legacyNullNameUserId = insertL1User(jdbc, null, "legacynull." + suffix + "@dut.udn.vn", true);
            MvcResult legacyNullGetRes = ctx.mvc().perform(get(BASE + "/nguoi-dung/" + legacyNullNameUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fullName").value(nullValue()))
                    .andExpect(jsonPath("$.active").value(true))
                    .andExpect(jsonPath("$.authzVersion").value(0))
                    .andReturn();
            String legacyNullEtag = legacyNullGetRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(patch(BASE + "/nguoi-dung/" + legacyNullNameUserId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, legacyNullEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Khoa tai khoan legacy khong co ho ten\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fullName").value(nullValue()))
                    .andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.authzVersion").value(1));

            // Legacy user with dang_hoat_dong IS NULL: must appear in ?active=false and be excluded from ?active=true
            String legacyNullActiveEmail = "legacynullactive." + suffix + "@dut.udn.vn";
            long legacyNullActiveUserId = jdbc.queryForObject(
                    "SET NOCOUNT ON; INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong) VALUES (N'Legacy Null Active', ?, NULL); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                    Long.class,
                    legacyNullActiveEmail);
            ctx.mvc().perform(get(BASE + "/nguoi-dung?active=false&keyword=" + legacyNullActiveEmail)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].userId").value(String.valueOf(legacyNullActiveUserId)))
                    .andExpect(jsonPath("$.items[0].active").value(false));
            ctx.mvc().perform(get(BASE + "/nguoi-dung?active=true&keyword=" + legacyNullActiveEmail)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)));

            // 8. Replay after actor loses ctsv.roles.manage -> 403 PERMISSION_REVOKED_OR_CHANGED (never replays!)
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    adminGrantId);
            assertThatThrownBy(() -> ctx.identityService().createIdentity(
                    new ActorSession(adminUserId, adminAccId, 1L),
                    UUID.fromString(activateKey),
                    new CreateIdentityCommand(
                            targetAccId.toString(), "Tran Can Bo", "target." + suffix + "@dut.udn.vn",
                            List.of(new AuthzAdminDtos.ProfileAttachment("staff", linkedStaffId)),
                            "Kich hoat L1A cho can bo moi")))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(403);
                        assertThat(ex.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                        assertThat(ex.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                    });
        });

        assertCleanBaseline(verifyJdbc, null);
    }

    @Test
    void concurrentTwoConnectionActivationRacesHandleConflictAndSameKeyReplayWithoutDeadlock() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var jdbc = env.jdbc();
        var auth = env.auth();
        var identityService = env.identityService();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var createdUsers = new ArrayList<Long>();
        var createdAccounts = new ArrayList<UUID>();
        var raceKeys = new ArrayList<UUID>();

        try {
            UUID adminAcc = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.admin." + suffix, true, true);
            createdAccounts.add(adminAcc);
            long adminUserId = insertL1User(jdbc, "Race Admin", "raceid.admin." + suffix + "@dut.udn.vn", true);
            createdUsers.add(adminUserId);
            bindVerifiedLogin(jdbc, adminUserId, auth.issuer(), adminAcc);
            insertCanonicalGrant(jdbc, adminUserId, "admin_ctsv", "CTSV");
            var adminSession = new ActorSession(adminUserId, adminAcc, 1L);

            // Race A: 2 distinct Idempotency-Keys targeting SAME Auth account -> 1 wins 201, 1 gets 409 BUSINESS_STATE_CONFLICT
            UUID targetAccA = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.tA." + suffix, true, true);
            createdAccounts.add(targetAccA);
            UUID k1 = UUID.randomUUID();
            UUID k2 = UUID.randomUUID();
            raceKeys.add(k1);
            raceKeys.add(k2);
            var raceDiffKey = runConcurrent(
                    () -> identityService.createIdentity(adminSession, k1, new CreateIdentityCommand(
                            targetAccA.toString(), "Race A1", "racea1." + suffix + "@dut.udn.vn",
                            List.of(), RACE_REASON_PREFIX + "activate-1")),
                    () -> identityService.createIdentity(adminSession, k2, new CreateIdentityCommand(
                            targetAccA.toString(), "Race A2", "racea2." + suffix + "@dut.udn.vn",
                            List.of(), RACE_REASON_PREFIX + "activate-2")));
            raceDiffKey.successResults().stream()
                    .map(r -> Long.parseLong(r.body().userId()))
                    .distinct()
                    .forEach(createdUsers::add);
            assertThat(raceDiffKey.successCount()).isEqualTo(1);
            assertThat(raceDiffKey.failureErrorCodes()).containsExactly("BUSINESS_STATE_CONFLICT");
            assertThat(raceDiffKey.deadlockCount()).isZero();

            // Race B: 2 concurrent requests with SAME Idempotency-Key & SAME payload -> BOTH succeed 201 (1 created + 1 replayed!)
            UUID targetAccB = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.tB." + suffix, true, true);
            createdAccounts.add(targetAccB);
            UUID sharedKey = UUID.randomUUID();
            raceKeys.add(sharedKey);
            var sameCmd = new CreateIdentityCommand(
                    targetAccB.toString(), "Race Same Key", "racesame." + suffix + "@dut.udn.vn",
                    List.of(), RACE_REASON_PREFIX + "same-key-replay");
            var raceSameKey = runConcurrent(
                    () -> identityService.createIdentity(adminSession, sharedKey, sameCmd),
                    () -> identityService.createIdentity(adminSession, sharedKey, sameCmd));
            raceSameKey.successResults().stream()
                    .map(r -> Long.parseLong(r.body().userId()))
                    .distinct()
                    .forEach(createdUsers::add);
            assertThat(raceSameKey.successCount()).isEqualTo(2);
            assertThat(raceSameKey.failureErrorCodes()).isEmpty();
            assertThat(raceSameKey.deadlockCount()).isZero();
            assertThat(raceSameKey.successResults().stream().map(r -> r.body().userId()).distinct().count()).isEqualTo(1);
            assertThat(raceSameKey.successResults().stream().map(AuthzAdminDtos.AdminResult::idempotencyReplayed).toList())
                    .containsExactlyInAnyOrder(Boolean.FALSE, Boolean.TRUE);

            // Race C: 2 concurrent PATCH /nguoi-dung/{userId} with SAME ETag (authz_version CAS) -> 1 wins 200, 1 gets 412 ETAG_MISMATCH
            UUID targetAccC = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.tC." + suffix, true, true);
            createdAccounts.add(targetAccC);
            long targetUserC = insertL1User(jdbc, "Race Patch Initial", "racepatch." + suffix + "@dut.udn.vn", true);
            createdUsers.add(targetUserC);
            bindVerifiedLogin(jdbc, targetUserC, auth.issuer(), targetAccC);
            String initialEtagC = identityService.getIdentity(adminSession, targetUserC).etag();

            var racePatchCas = runConcurrent(
                    () -> identityService.updateIdentity(adminSession, targetUserC, initialEtagC,
                            new UpdateIdentityCommand(true, "Race Patch One", false, null, false, null, false, null,
                                    RACE_REASON_PREFIX + "patch-cas-1")),
                    () -> identityService.updateIdentity(adminSession, targetUserC, initialEtagC,
                            new UpdateIdentityCommand(true, "Race Patch Two", false, null, false, null, false, null,
                                    RACE_REASON_PREFIX + "patch-cas-2")));

            assertThat(racePatchCas.successCount()).isEqualTo(1);
            assertThat(racePatchCas.failureErrorCodes()).containsExactly("ETAG_MISMATCH");
            assertThat(racePatchCas.deadlockCount()).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT authz_version FROM dbo.nguoi_dung WHERE id = ?", Long.class, targetUserC))
                    .isEqualTo(1L);

            // Race D: 2 distinct Auth accounts racing POST /nguoi-dung with SAME normalized email -> 1 wins 201, 1 gets 409 BUSINESS_STATE_CONFLICT
            UUID targetAccD1 = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.tD1." + suffix, true, true);
            UUID targetAccD2 = createAuthAccount(jdbc, ctsvUserRoleId, "raceid.tD2." + suffix, true, true);
            createdAccounts.add(targetAccD1);
            createdAccounts.add(targetAccD2);
            UUID kd1 = UUID.randomUUID();
            UUID kd2 = UUID.randomUUID();
            raceKeys.add(kd1);
            raceKeys.add(kd2);
            String sharedEmail = "racedup." + suffix + "@dut.udn.vn";
            var raceDupEmail = runConcurrent(
                    () -> identityService.createIdentity(adminSession, kd1, new CreateIdentityCommand(
                            targetAccD1.toString(), "Race Dup Email 1", sharedEmail,
                            List.of(), RACE_REASON_PREFIX + "dup-email-1")),
                    () -> identityService.createIdentity(adminSession, kd2, new CreateIdentityCommand(
                            targetAccD2.toString(), "Race Dup Email 2", sharedEmail.toUpperCase(),
                            List.of(), RACE_REASON_PREFIX + "dup-email-2")));
            raceDupEmail.successResults().stream()
                    .map(r -> Long.parseLong(r.body().userId()))
                    .distinct()
                    .forEach(createdUsers::add);
            assertThat(raceDupEmail.successCount()).isEqualTo(1);
            assertThat(raceDupEmail.failureErrorCodes()).containsExactly("BUSINESS_STATE_CONFLICT");
            assertThat(raceDupEmail.deadlockCount()).isZero();
        } finally {
            cleanupRaceRows(jdbc, raceKeys, createdUsers, createdAccounts);
        }

        assertCleanBaseline(jdbc, null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void expiredAdminCannotAttachProfileAfterWaitingForStaffLock(boolean patchExisting) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var setup = new JdbcTemplate(source);
        boolean existingSource = setup.queryForObject(
                "SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma = 'DAOTAO'", Integer.class) > 0;
        long sourceId = ensureExternalSystem(setup, "DAOTAO");
        long staff = insertUnboundStaff(setup, sourceId, suffix, "CB" + suffix, "Lock test");
        try (var blocker = source.getConnection(); var pool = Executors.newSingleThreadExecutor()) {
            blocker.setAutoCommit(false);
            var holder = new JdbcTemplate(new SingleConnectionDataSource(blocker, true));
            holder.queryForObject("SELECT id FROM dbo.can_bo WITH (UPDLOCK, ROWLOCK) WHERE id = ?", Long.class, staff);
            var task = pool.submit(() -> {
                withSavepointRollback(source, mapper, ctx -> {
                    var jdbc = ctx.jdbc();
                    UUID admin = createAuthAccount(jdbc, ctsvUserRoleId, "wait.admin." + suffix, true, true);
                    long actorId = insertL1User(jdbc, "Wait admin", "wa" + suffix + "@example.org", true);
                    bindVerifiedLogin(jdbc, actorId, ctx.issuer(), admin);
                    UUID target = createAuthAccount(jdbc, ctsvUserRoleId, "wait.target." + suffix, true, true);
                    insertVerifiedProfileLink(jdbc, admin, target, "DAOTAO", "staff", suffix);
                    var actor = new ActorSession(actorId, admin, 1L);
                    var links = List.of(new AuthzAdminDtos.ProfileAttachment("staff", staff));
                    String email = "wt" + suffix + "@example.org";
                    long userId = patchExisting ? insertL1User(jdbc, "Wait user", email, true) : 0;
                    if (patchExisting) {
                        bindVerifiedLogin(jdbc, userId, ctx.issuer(), target);
                    }
                    insertCanonicalGrant(jdbc, actorId, "admin_ctsv", "CTSV", dbUtcNow(jdbc).plusSeconds(2));
                    var service = ctx.identityService();
                    assertThatThrownBy(() -> {
                        if (patchExisting) {
                            var tag = service.getIdentity(actor, userId).etag();
                            service.updateIdentity(actor, userId, tag, new UpdateIdentityCommand(
                                    false, null, false, null, false, null, true, links, "Attach after wait"));
                        } else {
                            service.createIdentity(actor, UUID.randomUUID(), new CreateIdentityCommand(
                                    target.toString(), "Wait user", email, links, "Activate after wait"));
                        }
                    }).isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(403);
                        assertThat(ex.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                    });
                    assertThat(jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.can_bo WHERE id = ?", Long.class, staff)).isNull();
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE dia_chi_email = ?",
                            Integer.class, email)).isEqualTo(patchExisting ? 1 : 0);
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE actor_user_id = ?",
                            Integer.class, actorId)).isZero();
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.authz_idempotency_receipt", Integer.class)).isZero();
                });
                return null;
            });
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (holder.queryForObject("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id = @@SPID",
                        Integer.class) == 0) {
                    if (task.isDone()) {
                        task.get();
                        throw new AssertionError("The command completed without waiting for the profile");
                    }
                    assertThat(System.nanoTime()).as("command reached profile lock").isLessThan(deadline);
                    Thread.sleep(25);
                }
                // Only release the profile after the two-second grant has expired on the DB clock.
                holder.execute("WAITFOR DELAY '00:00:02'");
            } finally {
                blocker.rollback();
            }
            task.get(10, TimeUnit.SECONDS);
        } finally {
            setup.update("DELETE FROM dbo.can_bo WHERE id = ? AND nguoi_dung_id IS NULL", staff);
            if (!existingSource) {
                setup.update("DELETE FROM dbo.he_thong_ngoai WHERE id = ?", sourceId);
            }
        }
    }

    private long ensureExternalSystem(JdbcTemplate jdbc, String code) {
        var ids = jdbc.queryForList("SELECT id FROM dbo.he_thong_ngoai WHERE ma = ?", Long.class, code);
        if (!ids.isEmpty()) {
            return ids.getFirst();
        }
        return jdbc.queryForObject(
                "SET NOCOUNT ON; INSERT dbo.he_thong_ngoai(ma, ten, dang_hoat_dong) VALUES (?, ?, 1); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                Long.class, code, code);
    }

    static void insertVerifiedProfileLink(
            JdbcTemplate jdbc, UUID actorAccId, UUID targetAccId, String sourceSystem, String profileType, String sourceId) {
        UUID eventId = UUID.randomUUID();
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.NhatKyAuth(SuKienID, MaTuongQuan, ThoiDiem, ActorID, TaiKhoanDichID, HanhDong, LyDo)
                VALUES (?, ?, @now, ?, ?, N'ACCOUNT_LINKS_CHANGED', N'Synthetic AUTHZ-05 IT')
                """, eventId.toString(), UUID.randomUUID().toString(), actorAccId.toString(), targetAccId.toString());
        long auditId = jdbc.queryForObject("SELECT ID FROM dbo.NhatKyAuth WHERE SuKienID = ?", Long.class, eventId.toString());
        jdbc.update("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                INSERT dbo.LienKetHoSo(TaiKhoanID, HeThongNguon, LoaiHoSo, DinhDanhNguon, TaoLuc, XacMinhLuc, CanCuXacMinh, NhatKyTaoID)
                VALUES (?, ?, ?, ?, @now, @now, N'Verified synthetic test', ?)
                """, targetAccId.toString(), sourceSystem, profileType, sourceId, auditId);
    }

    private long insertUnboundStaff(JdbcTemplate jdbc, long sourceId, String extId, String maCb, String fullName) {
        return jdbc.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, ma_cb, ho_ten, nguoi_dung_id)
                VALUES (?, ?, ?, ?, NULL);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, sourceId, extId, maCb, fullName);
    }

    static long insertUnboundStudent(JdbcTemplate jdbc, long sourceId, String extId, String mssv, String fullName) {
        return jdbc.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.sinh_vien(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, mssv, ho_ten, nguoi_dung_id)
                VALUES (?, ?, ?, ?, NULL);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, sourceId, extId, mssv, fullName);
    }
}
