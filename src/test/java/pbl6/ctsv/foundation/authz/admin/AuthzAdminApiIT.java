package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateGrantCommand;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.BASE;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.assertCleanBaseline;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureCtsvEmployment;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureGrantUnit;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertDeny;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

/**
 * Real SQL Server V79 integration test covering all 14 Group 3A/3B/3C AUTHZ Admin APIs:
 * direct grant lifecycle, multi-role UNION, per-grant DENY, admin_ctsv PATCH/revoke invariants,
 * 3-layer live actor guard (L0/L1A/L1B), role templates, kill-switches, afterCommit reload,
 * and 90-day audit window. Two-connection concurrency races live in {@link AuthzAdminConcurrencyIT}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzAdminApiIT {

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
    void group3aRequiresTemplateForNewGrantInSelectedModule() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            var admin = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "modadm-" + suffix, true, false, true);
            var staff = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "modstaff-" + suffix, true, true, true);
            fixtureCtsvEmployment(jdbc, staff, fixtureGrantUnit(jdbc, fixtureSource(jdbc), "120"), null);
            insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);

            // Synthetic second module. The fixture and both grants are rolled back with the test.
            long roleId = jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = 'cv_ctsv'", Long.class);
            String code = "shcn.test." + suffix;
            jdbc.update("INSERT dbo.quyen(ma, ma_phan_he, chi_doc) VALUES (?, 'SHCN', 0)", code);
            long permId = jdbc.queryForObject("SELECT id FROM dbo.quyen WHERE ma = ?", Long.class, code);
            jdbc.update("""
                    INSERT dbo.vai_tro_tran_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                    VALUES (?, ?, 'SHCN', 'TOAN_TRUONG')
                    """, roleId, permId);
            jdbc.update("""
                    INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                    VALUES (?, ?, 'SHCN', 'TOAN_TRUONG')
                    """, roleId, permId);
            Instant from = dbUtcNow(jdbc).minusSeconds(30).truncatedTo(ChronoUnit.SECONDS);
            String body = """
                    {"userId":"%d","roleCode":"cv_ctsv","moduleCode":"%s","effectiveFrom":"%s",
                     "effectiveTo":"%s","reason":"Cấp theo phân hệ đã chọn"}
                    """;
            Instant until = from.plusSeconds(3600);
            String shcn = body.formatted(staff.userId(), "SHCN", from, until);
            String key = UUID.randomUUID().toString();
            for (String module : List.of("DRL", "SHCN")) {
                ctx.mvc().perform(post(BASE + "/cap-quyen")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header("Idempotency-Key", module.equals("SHCN") ? key : UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON).content(body.formatted(staff.userId(), module, from, until)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.moduleCode").value(module))
                        .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions",
                                hasItem(module.equals("SHCN") ? code : "drl.round.manage")));
            }

            // Simulate removal of this module's last template entry after the form was loaded.
            jdbc.update("DELETE FROM dbo.vai_tro_quyen WHERE vai_tro_id = ? AND quyen_id = ?", roleId, permId);
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(shcn))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotency-Replayed", "true"));
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content(shcn))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.reused").value(true));
            String next = body.formatted(staff.userId(), "SHCN", until, until.plusSeconds(3600));
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content(next))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?",
                    Integer.class, staff.userId())).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE actor_user_id = ?",
                    Integer.class, admin.userId())).isEqualTo(2);
        });
        assertCleanBaseline(new JdbcTemplate(source), null);
    }

    @Test
    void group3aDirectGrantLifecycleDenyMultiRoleAndAdminProtection() throws Exception {
        var verifyJdbc = new JdbcTemplate(source);
        long catalogVersionBefore = verifyJdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);

        withSavepointRollback(source, mapper, true, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            var admin = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "admin3a-" + suffix, true, false, true);
            long adminGrantId = insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
            var finiteAdmin = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "finadm-" + suffix, true, false, true);
            Instant now = dbUtcNow(jdbc);
            long finiteAdminGrantId = insertCanonicalGrant(jdbc, finiteAdmin.userId(), "admin_ctsv", "CTSV", now.plus(3, ChronoUnit.DAYS));

            var staffTarget = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "staff3a-" + suffix, true, true, true);
            fixtureCtsvEmployment(jdbc, staffTarget, fixtureGrantUnit(jdbc, fixtureSource(jdbc), "120"), "CV1204");
            var noStaffTarget = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "nostaff3a-" + suffix, true, false, true);
            var disabledTarget = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "disabled3a-" + suffix, false, true, true);

            ctx.setActor(admin);
            Instant from = now.minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
            Instant to = now.plus(10, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

            // 1. POST /cap-quyen with manual DENY -> 201 Created + Location + ETag + Idempotency-Replayed: false
            String createKey = UUID.randomUUID().toString();
            String createBody = """
                    {
                      "userId": "%d",
                      "roleCode": "cv_ctsv",
                      "moduleCode": "DRL",
                      "effectiveFrom": "%s",
                      "effectiveTo": "%s",
                      "deniedPermissionCodes": ["drl.round.manage"],
                      "reason": "Cap quyen chuyen vien DRL dot hoc ky 1"
                    }
                    """.formatted(staffTarget.userId(), from, to);

            MvcResult createRes = ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", createKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createBody))
                    .andExpect(status().isCreated())
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andExpect(header().string(HttpHeaders.LOCATION, containsString(BASE + "/cap-quyen/")))
                    .andExpect(header().string("Idempotency-Replayed", "false"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE))
                    .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                    .andExpect(header().exists(AuthzWebAdvice.HEADER_REVISION))
                    .andExpect(jsonPath("$.roleCode").value("cv_ctsv"))
                    .andExpect(jsonPath("$.moduleCode").value("DRL"))
                    .andExpect(jsonPath("$.reused").doesNotExist())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ACTIVE"))
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("drl.round.manage")))
                    .andReturn();

            JsonNode createdJson = mapper.readTree(createRes.getResponse().getContentAsString());
            String cvGrantId = createdJson.get("grantId").asText();
            String cvEtag = createRes.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(createdJson.get("email").asText()).isEqualTo("staff3a-" + suffix + "@dut.udn.vn");
            insertDeny(jdbc, adminGrantId, "ctsv.users.manage", admin.userId());
            var minimalTag = ctx.mvc().perform(get(BASE+"/cap-quyen/"+cvGrantId).header(HttpHeaders.AUTHORIZATION,"Bearer valid-token"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.email").doesNotHaveJsonPath())
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(minimalTag).isNotBlank().isNotEqualTo(cvEtag);
            ctx.mvc().perform(get(BASE+"/cap-quyen").param("userId",createdJson.get("userId").asText())
                            .header(HttpHeaders.AUTHORIZATION,"Bearer valid-token"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].etag").value(minimalTag));
            ctx.mvc().perform(post(BASE + "/cap-quyen").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", createKey).contentType(MediaType.APPLICATION_JSON).content(createBody))
                    .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(jsonPath("$.grantId").value(cvGrantId))
                    .andExpect(header().string(HttpHeaders.ETAG,minimalTag))
                    .andExpect(jsonPath("$.etag").value(minimalTag))
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            // Simulate a concurrent commit between lookup and lock. Only the first lookup misses.
            Mockito.doReturn(Optional.empty()).doCallRealMethod().when(ctx.support())
                    .lookupReceipt(Mockito.eq(admin.userId()), Mockito.eq("POST"),
                            Mockito.eq(BASE+"/cap-quyen"), Mockito.eq(UUID.fromString(createKey)),
                            Mockito.anyString(), Mockito.eq(AuthzAdminDtos.GrantDetailResponse.class));
            ctx.mvc().perform(post(BASE + "/cap-quyen").header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", createKey).contentType(MediaType.APPLICATION_JSON).content(createBody))
                    .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(jsonPath("$.grantId").value(cvGrantId))
                    .andExpect(header().string(HttpHeaders.ETAG,minimalTag))
                    .andExpect(jsonPath("$.etag").value(minimalTag))
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            jdbc.update("DELETE dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id=?", adminGrantId);

            // 2. Idempotency replay with exact key & payload -> 201 + Idempotency-Replayed: true
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", createKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createBody))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(header().string(HttpHeaders.ETAG, cvEtag))
                    .andExpect(jsonPath("$.grantId").value(cvGrantId));

            // 3. Same Idempotency-Key with modified payload -> 409 IDEMPOTENCY_KEY_REUSED
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", createKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createBody.replace("hoc ky 1", "hoc ky 2")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));

            // 4. Exact 2-bound match with NEW Idempotency-Key -> 200 OK, reused: true, preserves old DENY
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "effectiveTo": "%s",
                                      "deniedPermissionCodes": [],
                                      "reason": "Gui lai dung 2 moc hieu luc"
                                    }
                                    """.formatted(staffTarget.userId(), from, to)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.grantId").value(cvGrantId))
                    .andExpect(jsonPath("$.reused").value(true))
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("drl.round.manage")));

            // 5. Validation & overlap: effectiveTo <= now -> 400; partial overlap same (user, role, module) -> 409 GRANT_TIME_OVERLAP
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "pho_truong_phong",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "effectiveTo": "%s",
                                      "reason": "Thu cap voi moc ket thuc trong qua khu"
                                    }
                                    """.formatted(staffTarget.userId(), now.minus(10, ChronoUnit.MINUTES), now.minus(1, ChronoUnit.MINUTES))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "effectiveTo": "%s",
                                      "reason": "Thu cap chong mot phan khoang hieu luc"
                                    }
                                    """.formatted(staffTarget.userId(), from.plus(1, ChronoUnit.DAYS), to.plus(5, ChronoUnit.DAYS))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_TIME_OVERLAP"));

            // 6. Multi-role simultaneous grant: pho_truong_phong/DRL on SAME user -> 201 Created
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "pho_truong_phong",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "reason": "Kiem nhiem pho truong phong DRL"
                                    }
                                    """.formatted(staffTarget.userId(), from)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.roleCode").value("pho_truong_phong"));

            // 7. PUT /cap-quyen/{id}/ngoai-le-chan: untick drl.round.read & recheck drl.round.manage
            MvcResult denyRes = ctx.mvc().perform(put(BASE + "/cap-quyen/" + cvGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "deniedPermissionCodes": ["drl.round.read"],
                                      "reason": "Bo tich drl.round.read va tich lai drl.round.manage"
                                    }
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("drl.round.read")))
                    .andReturn();
            String cvEtagAfterDeny = denyRes.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(cvEtagAfterDeny).isNotEqualTo(cvEtag);

            // Stale ETag -> 412; out-of-ceiling -> 422
            ctx.mvc().perform(put(BASE + "/cap-quyen/" + cvGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[],\"reason\":\"Thu ghi voi ETag cu\"}"))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));

            ctx.mvc().perform(put(BASE + "/cap-quyen/" + cvGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterDeny)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[\"drl.round.approve\"],\"reason\":\"Quyen ngoai tran vai tro\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("SCOPE_CEILING_VIOLATION"));

            // 8. GET /nguoi-dung/{userId}/hieu-luc proves multi-role UNION
            ctx.mvc().perform(get(BASE + "/nguoi-dung/" + staffTarget.userId() + "/hieu-luc")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                    .andExpect(jsonPath("$.managementPermissions.DRL", hasItem("drl.round.read")))
                    .andExpect(jsonPath("$.managementPermissions.DRL", hasItem("drl.round.manage")))
                    .andExpect(jsonPath("$.managementPermissions.DRL", hasItem("drl.round.approve")));

            // 9. GET /cap-quyen (batch DENY, consistent @now) + GET /cap-quyen/{id}
            ctx.mvc().perform(get(BASE + "/cap-quyen?userId=" + staffTarget.userId() + "&moduleCode=DRL&status=ACTIVE")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.page.totalElements").value(2));

            ctx.mvc().perform(get(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, cvEtagAfterDeny))
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ACTIVE"));

            // 10. PATCH /cap-quyen/{id}: ACTIVE effectiveFrom blocked -> 409; past effectiveTo -> 400;
            //     clearEffectiveTo -> 200 (effectiveTo=null preserving DENY); extend effectiveTo -> 200 preserving DENY
            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterDeny)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveFrom": "%s",
                                      "reason": "Thu sua ngay bat dau ban dang hieu luc"
                                    }
                                    """.formatted(from.plus(5, ChronoUnit.MINUTES))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_ALREADY_ACTIVE"));

            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterDeny)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Thu lui moc ket thuc ve qua khu"
                                    }
                                    """.formatted(now.minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            MvcResult clearToRes = ctx.mvc().perform(patch(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterDeny)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"clearEffectiveTo\":true,\"reason\":\"Chuyen ban cap chuyen vien sang khong thoi han\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveTo").value(nullValue()))
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("drl.round.read")))
                    .andReturn();
            String cvEtagAfterClearTo = clearToRes.getResponse().getHeader(HttpHeaders.ETAG);

            Instant extendedTo = to.plus(20, ChronoUnit.DAYS);
            MvcResult extendRes = ctx.mvc().perform(patch(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterClearTo)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Gia han them 20 ngay cho chuyen vien"
                                    }
                                    """.formatted(extendedTo)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("drl.round.read")))
                    .andReturn();
            String cvEtagAfterExtend = extendRes.getResponse().getHeader(HttpHeaders.ETAG);

            // 11. POST /thu-hoi on ACTIVE -> ENDED; editing ENDED -> 409 GRANT_ALREADY_ENDED
            MvcResult revokeRes = ctx.mvc().perform(post(BASE + "/cap-quyen/" + cvGrantId + "/thu-hoi")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagAfterExtend)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Ket thuc nhiem vu chuyen vien DRL\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ENDED"))
                    .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions", hasSize(0)))
                    .andReturn();
            String cvEtagEnded = revokeRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvEtagEnded)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"clearEffectiveTo\":true,\"reason\":\"Thu sua ban da thu hoi\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_ALREADY_ENDED"));

            // 12. SCHEDULED grant after gap + cancel via /thu-hoi -> [t, t)
            Instant futureFrom = now.plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
            Instant futureTo = now.plus(60, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
            MvcResult schedRes = ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "effectiveTo": "%s",
                                      "reason": "Cap lai theo lich hoc ky sau"
                                    }
                                    """.formatted(staffTarget.userId(), futureFrom, futureTo)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("SCHEDULED"))
                    .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions", hasSize(0)))
                    .andExpect(jsonPath("$.effectiveBreakdown.projectedPermissions", hasItem("drl.round.read")))
                    .andReturn();
            String schedId = mapper.readTree(schedRes.getResponse().getContentAsString()).get("grantId").asText();
            String schedEtag = schedRes.getResponse().getHeader(HttpHeaders.ETAG);

            // PATCH SCHEDULED effectiveFrom -> 200 OK; PATCH overlap with second SCHEDULED grant -> 409 GRANT_TIME_OVERLAP
            Instant movedFutureFrom = futureFrom.plus(2, ChronoUnit.DAYS);
            MvcResult patchSchedRes = ctx.mvc().perform(patch(BASE + "/cap-quyen/" + schedId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, schedEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveFrom": "%s",
                                      "reason": "Dieu chinh ngay bat dau lich cap quyen"
                                    }
                                    """.formatted(movedFutureFrom)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveFrom").value(movedFutureFrom.toString()))
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("SCHEDULED"))
                    .andReturn();
            schedEtag = patchSchedRes.getResponse().getHeader(HttpHeaders.ETAG);

            Instant laterFrom = now.plus(70, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
            Instant laterTo = now.plus(90, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "effectiveTo": "%s",
                                      "reason": "Cap lich dot ke tiep khong chong khoang"
                                    }
                                    """.formatted(staffTarget.userId(), laterFrom, laterTo)))
                    .andExpect(status().isCreated());

            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + schedId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, schedEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Thu gia han chong khoang voi ban cap sau"
                                    }
                                    """.formatted(laterFrom.plus(5, ChronoUnit.DAYS))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_TIME_OVERLAP"));

            ctx.mvc().perform(post(BASE + "/cap-quyen/" + schedId + "/thu-hoi")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, schedEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Huy lich cap quyen chua bat dau\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ENDED"))
                    .andExpect(jsonPath("$.effectiveTo").value(movedFutureFrom.toString()));

            // 13. Staff identity required (422), disabled target (409), & GET /hieu-luc for disabled L1A user returns empty permissions!
            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "reason": "Thu cap cho user khong co ho so can bo"
                                    }
                                    """.formatted(noStaffTarget.userId(), from)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("STAFF_IDENTITY_REQUIRED"));

            ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "userId": "%d",
                                      "roleCode": "cv_ctsv",
                                      "moduleCode": "DRL",
                                      "effectiveFrom": "%s",
                                      "reason": "Thu cap cho user bi vo hieu hoa"
                                    }
                                    """.formatted(disabledTarget.userId(), from)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("TARGET_ACCOUNT_DISABLED"));

            // Disabled L1A account with an active underlying grant MUST report 0 effective permissions on GET /hieu-luc
            insertCanonicalGrant(jdbc, disabledTarget.userId(), "cv_ctsv", "DRL");
            ctx.mvc().perform(get(BASE + "/nguoi-dung/" + disabledTarget.userId() + "/hieu-luc")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.platformPermissions", hasSize(0)))
                    .andExpect(jsonPath("$.managementPermissions.DRL").doesNotExist());

            // 14. admin_ctsv invariants: protected DENY (409), non-protected ctsv.sync.manage DENY allowed (200),
            //     revoke self-lockout (409), PATCH time-bomb self-lockout (409),
            //     AND finiteAdmin attempting PATCH time-bomb on sole indefinite admin -> 409 LAST_ADMIN_PROTECTED!
            MvcResult adminGrantRes = ctx.mvc().perform(get(BASE + "/cap-quyen/" + adminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            String adminGrantEtag = adminGrantRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(put(BASE + "/cap-quyen/" + adminGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[\"ctsv.roles.manage\"],\"reason\":\"Thu chan quyen bao ve\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PROTECTED_PERMISSION_LOCKED"));

            // Non-protected CTSV permission (ctsv.sync.manage) CAN be unticked at Level 3A while ctsv.roles.manage stays effective
            MvcResult adminDenySyncRes = ctx.mvc().perform(put(BASE + "/cap-quyen/" + adminGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[\"ctsv.sync.manage\"],\"reason\":\"Bo tich ctsv.sync.manage rieng le\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", contains("ctsv.sync.manage")))
                    .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions", hasItem("ctsv.roles.manage")))
                    .andReturn();
            adminGrantEtag = adminDenySyncRes.getResponse().getHeader(HttpHeaders.ETAG);

            MvcResult adminRestoreSyncRes = ctx.mvc().perform(put(BASE + "/cap-quyen/" + adminGrantId + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[],\"reason\":\"Khoi phuc ctsv.sync.manage cho admin\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.deniedPermissions", hasSize(0)))
                    .andReturn();
            adminGrantEtag = adminRestoreSyncRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(post(BASE + "/cap-quyen/" + adminGrantId + "/thu-hoi")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Thu tu thu hoi admin_ctsv cua chinh minh\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));

            // PATCH time-bomb on own indefinite admin_ctsv -> 409 SELF_LOCKOUT_FORBIDDEN (rolled back)
            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + adminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Thu tu dat thoi han cho ban admin vo thoi han"
                                    }
                                    """.formatted(now.plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));

            // A future grant is also protected even though cancelling it leaves the active admin set unchanged.
            var scheduled = ctx.mvc().perform(post(BASE + "/cap-quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"userId":"%d","roleCode":"admin_ctsv","moduleCode":"CTSV",
                                     "effectiveFrom":"%s","reason":"Hen quyen quan tri ky tiep theo"}
                                    """.formatted(finiteAdmin.userId(), now.plus(4, ChronoUnit.DAYS))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("SCHEDULED"))
                    .andReturn().getResponse();
            ctx.setActor(finiteAdmin);
            ctx.mvc().perform(post(scheduled.getHeader(HttpHeaders.LOCATION) + "/thu-hoi")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, scheduled.getHeader(HttpHeaders.ETAG))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Thu tu huy lich quan tri\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));
            ctx.grantService().revokeGrant(admin.session(1L),
                    mapper.readTree(scheduled.getContentAsString()).get("grantId").asLong(),
                    scheduled.getHeader(HttpHeaders.ETAG), "Quan tri vien khac huy lich");

            // Finite admin attempting PATCH time-bomb on the sole indefinite admin -> 409 LAST_ADMIN_PROTECTED (rolled back)
            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + adminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Admin huu han thu dat han cho admin vo thoi han duy nhat"
                                    }
                                    """.formatted(now.plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("LAST_ADMIN_PROTECTED"));

            // Finite admin attempting PATCH time-bomb (effectiveTo = NOW + 5s) on OWN finite admin_ctsv grant -> 409 SELF_LOCKOUT_FORBIDDEN
            MvcResult finiteAdminGrantRes = ctx.mvc().perform(get(BASE + "/cap-quyen/" + finiteAdminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            String finiteAdminGrantEtag = finiteAdminGrantRes.getResponse().getHeader(HttpHeaders.ETAG);

            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + finiteAdminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, finiteAdminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "effectiveTo": "%s",
                                      "reason": "Admin huu han thu tu dat bom hen gio 5 giay"
                                    }
                                    """.formatted(dbUtcNow(jdbc).plus(5, ChronoUnit.SECONDS))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));

            ctx.mvc().perform(get(BASE + "/cap-quyen/" + finiteAdminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, finiteAdminGrantEtag));

            // Boundary check: finiteAdmin clearing effectiveTo (making own admin_ctsv indefinite) is permitted -> 200 OK
            ctx.mvc().perform(patch(BASE + "/cap-quyen/" + finiteAdminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, finiteAdminGrantEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "clearEffectiveTo": true,
                                      "reason": "Nang ban cap admin_ctsv huu han len vo thoi han"
                                    }
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveTo").value(nullValue()))
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ACTIVE"));

            // Verify rollbacks kept adminGrant ACTIVE & unbounded (effectiveTo == null)
            ctx.setActor(admin);
            ctx.mvc().perform(get(BASE + "/cap-quyen/" + adminGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.grantStatus").value("ACTIVE"))
                    .andExpect(jsonPath("$.effectiveTo").value(nullValue()));

            // 15. Live 3-layer actor re-check inside write TX (bypassing EntryFilter via direct service call):
            //     (a) Replay after actor loses ctsv.roles.manage -> 403 PERMISSION_REVOKED_OR_CHANGED (never replays!)
            //     (b) Actor disabled at L1A -> 403 ACCOUNT_DISABLED; actor disabled at L0 -> 401 TOKEN_REVOKED
            jdbc.update(
                    "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id = ?",
                    adminGrantId);
            assertThatThrownBy(() -> ctx.grantService().createGrant(
                    admin.session(1L),
                    UUID.fromString(createKey),
                    new CreateGrantCommand(
                            staffTarget.userId(), "cv_ctsv", "DRL", from, to,
                            List.of("drl.round.manage"), "Cap quyen chuyen vien DRL dot hoc ky 1")))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(403);
                        assertThat(ex.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                        assertThat(ex.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                    });

            // Restore grant, then test L1A disabled and L0 disabled mid-flight (even with active grant!)
            jdbc.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den = NULL WHERE id = ?", adminGrantId);
            jdbc.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong = 0 WHERE id = ?", admin.userId());
            assertThatThrownBy(() -> ctx.grantService().getGrant(admin.session(1L), adminGrantId))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(403);
                        assertThat(ex.errorCode()).isEqualTo("ACCOUNT_DISABLED");
                    });

            jdbc.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong = 1 WHERE id = ?", admin.userId());
            jdbc.update(
                    "UPDATE dbo.TaiKhoan SET TrangThai = 0, PhienBanToken = PhienBanToken + 1 WHERE ID = ?",
                    admin.accountId().toString());
            assertThatThrownBy(() -> ctx.grantService().getGrant(admin.session(1L), adminGrantId))
                    .isInstanceOfSatisfying(AuthzException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(401);
                        assertThat(ex.errorCode()).isEqualTo("TOKEN_REVOKED");
                    });
        });

        assertCleanBaseline(verifyJdbc, catalogVersionBefore);
    }

    @Test
    void adminTemplateCanRemoveAndRestoreUserManagementWithoutChangingExistingGrants() throws Exception {
        var verify = new JdbcTemplate(source);
        long revision = verify.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1", Long.class);
        withSavepointRollback(source, mapper, ctx -> {
            var admin = createVerifiedUser(ctx.jdbc(), ctsvUserRoleId, ctx.issuer(),
                    "m3-" + UUID.randomUUID().toString().substring(0, 8), true, false, true);
            long grant = insertCanonicalGrant(ctx.jdbc(), admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            String template = BASE + "/vai-tro/admin_ctsv/phan-he/CTSV/quyen";
            String tag = ctx.mvc().perform(get(template).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions", hasSize(3)))
                    .andExpect(jsonPath("$.permissions[?(@.permissionCode=='ctsv.users.manage')].locked", contains(false)))
                    .andExpect(jsonPath("$.permissions[?(@.permissionCode=='ctsv.users.manage')].granted", contains(true)))
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            for (boolean enable : List.of(false, true)) {
                var codes = enable ? List.of("ctsv.roles.manage", "ctsv.sync.manage", "ctsv.users.manage")
                        : List.of("ctsv.roles.manage", "ctsv.sync.manage");
                var payload = Map.of("permissionCodes", codes, "reason", "Dieu chinh mau quan tri he thong");
                tag = ctx.mvc().perform(put(template).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                                .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsBytes(payload)))
                        .andExpect(status().isOk())
                        .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c" + (revision + (enable ? 2 : 1)) + "-u0"))
                        .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
                ctx.mvc().perform(get(BASE + "/cap-quyen/" + grant).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions", containsInAnyOrder(codes.toArray())));
            }
            ctx.mvc().perform(get(BASE + "/nhat-ky?actorUserId=" + admin.userId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].action", contains("ROLE_TEMPLATE_UPDATE", "ROLE_TEMPLATE_UPDATE")));
        });
        assertCleanBaseline(verify, revision);
    }

    @Test
    void group3bAnd3cRoleTemplatesKillSwitchesAndAuditLog() throws Exception {
        var verifyJdbc = new JdbcTemplate(source);
        long catalogVersionBefore = verifyJdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);

        withSavepointRollback(source, mapper, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            var admin = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "admin3bc-" + suffix, true, false, true);
            insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
            var staffTarget = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "staff3bc-" + suffix, true, true, true);
            long cvGrantId = insertCanonicalGrant(jdbc, staffTarget.userId(), "cv_ctsv", "DRL");
            insertDeny(jdbc, cvGrantId, "drl.round.manage", admin.userId());
            ctx.setActor(admin);

            // 1. GET /vai-tro -> exact 8 canonical roles
            MvcResult rolesRes = ctx.mvc().perform(get(BASE + "/vai-tro")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(8)))
                    .andReturn();
            JsonNode rolesJson = mapper.readTree(rolesRes.getResponse().getContentAsString());
            String adminRoleEtag = null;
            String cvRoleEtag = null;
            for (JsonNode r : rolesJson) {
                if ("admin_ctsv".equals(r.get("roleCode").asText())) {
                    adminRoleEtag = r.get("etag").asText();
                    assertThat(r.get("protected").asBoolean()).isTrue();
                    assertThat(r.get("supportedModuleCodes").size()).isEqualTo(1);
                } else if ("cv_ctsv".equals(r.get("roleCode").asText())) {
                    cvRoleEtag = r.get("etag").asText();
                    assertThat(r.get("supportedModuleCodes").size()).isEqualTo(4);
                }
            }
            assertThat(adminRoleEtag).isNotBlank();
            assertThat(cvRoleEtag).isNotBlank();

            // 2. GET /vai-tro/{role}/phan-he/{module}/quyen -> composite ETag distinct from role.etag
            MvcResult tplRes = ctx.mvc().perform(get(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andExpect(jsonPath("$.roleCode").value("cv_ctsv"))
                    .andExpect(jsonPath("$.moduleCode").value("DRL"))
                    .andExpect(jsonPath("$.permissions[0].defaultDenied").doesNotExist())
                    .andReturn();
            String tplEtag = tplRes.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(tplEtag).isNotEqualTo(cvRoleEtag);

            // Invalid pair (admin_ctsv, DRL) -> 422; using role.etag instead of composite ETag -> 412
            ctx.mvc().perform(get(BASE + "/vai-tro/admin_ctsv/phan-he/DRL/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("SCOPE_CEILING_VIOLATION"));

            ctx.mvc().perform(put(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, cvRoleEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissionCodes\":[\"drl.round.read\"],\"reason\":\"Thu dung ETag cua role\"}"))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));

            // 3. PUT /vai-tro/cv_ctsv/phan-he/DRL/quyen: triggers REAL TransactionSynchronization.afterCommit() reload!
            String grantPath = BASE + "/cap-quyen/" + cvGrantId;
            String originalTag = ctx.mvc().perform(get(grantPath).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            MvcResult tplUpdatedRes = ctx.mvc().perform(put(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, tplEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "permissionCodes": ["drl.round.read", "drl.record.review"],
                                      "reason": "Tam go drl.round.manage khoi mau cv_ctsv DRL"
                                    }
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c" + (catalogVersionBefore + 1) + "-u0"))
                    .andReturn();
            String tplEtagAfterPut = tplUpdatedRes.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(ctx.catalogCache().currentSnapshot().catalogVersion()).isEqualTo(catalogVersionBefore + 1);

            // A template change invalidates the grant validator without modifying the grant row.
            ctx.mvc().perform(patch(grantPath)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, originalTag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"effectiveTo\":\"" + dbUtcNow(jdbc).plus(1, ChronoUnit.DAYS)
                                    + "\",\"reason\":\"Gia han sau thay doi mau\"}"))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
            var grantAfterTemplateChange = ctx.mvc().perform(get(grantPath)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, not(originalTag)))
                    .andExpect(jsonPath("$.effectiveBreakdown.inactiveDeniedPermissions", contains("drl.round.manage")))
                    .andExpect(jsonPath("$.effectiveBreakdown.templatePermissions", contains("drl.record.review", "drl.round.read")))
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            ctx.mvc().perform(get(BASE + "/cap-quyen?userId=" + staffTarget.userId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].etag").value(grantAfterTemplateChange));

            // Mandatory permission ctsv.roles.manage locked -> 409
            MvcResult adminTplRes = ctx.mvc().perform(get(BASE + "/vai-tro/admin_ctsv/phan-he/CTSV/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            ctx.mvc().perform(put(BASE + "/vai-tro/admin_ctsv/phan-he/CTSV/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminTplRes.getResponse().getHeader(HttpHeaders.ETAG))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissionCodes\":[\"ctsv.sync.manage\"],\"reason\":\"Thu go quyen bat buoc\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PROTECTED_PERMISSION_LOCKED"));

            // 4. GET /quyen validation (exact field name applicableModuleCode & requiredScope allowlist) + kill-switches
            ctx.mvc().perform(get(BASE + "/quyen?applicableModuleCode=INVALID")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("applicableModuleCode"));

            ctx.mvc().perform(get(BASE + "/quyen?requiredScope=INVALID_SCOPE")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("requiredScope"));

            MvcResult permsRes = ctx.mvc().perform(get(BASE + "/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode permsJson = mapper.readTree(permsRes.getResponse().getContentAsString());
            String rolesManageEtag = null;
            String syncManageEtag = null;
            String drlRoundReadEtag = null;
            for (JsonNode p : permsJson) {
                switch (p.get("permissionCode").asText()) {
                    case "ctsv.roles.manage" -> {
                        rolesManageEtag = p.get("etag").asText();
                        assertThat(p.get("protected").asBoolean()).isTrue();
                    }
                    case "ctsv.sync.manage" -> {
                        syncManageEtag = p.get("etag").asText();
                        assertThat(p.get("protected").asBoolean()).isFalse();
                    }
                    case "drl.round.read" -> drlRoundReadEtag = p.get("etag").asText();
                    default -> { }
                }
            }

            // Protected role & permission locked -> 409
            ctx.mvc().perform(patch(BASE + "/vai-tro/admin_ctsv/trang-thai")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, adminRoleEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Thu tat vai tro bao ve\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PROTECTED_ROLE_LOCKED"));

            ctx.mvc().perform(patch(BASE + "/quyen/ctsv.roles.manage/trang-thai")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, rolesManageEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Thu tat quyen bao ve\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PROTECTED_PERMISSION_LOCKED"));

            // Unprotected permission ctsv.sync.manage toggleable -> 200 OK
            ctx.mvc().perform(patch(BASE + "/quyen/ctsv.sync.manage/trang-thai")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, syncManageEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Tam khoa chuc nang dong bo\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false));

            // Toggling drl.round.read changes permissionActive -> composite template ETag MUST change -> stale ETag gets 412!
            ctx.mvc().perform(patch(BASE + "/quyen/drl.round.read/trang-thai")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, drlRoundReadEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Tam khoa quyen drl.round.read\"}"))
                    .andExpect(status().isOk());
            ctx.mvc().perform(get(grantPath).header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, not(grantAfterTemplateChange)))
                    .andExpect(jsonPath("$.effectiveBreakdown.killSwitchedPermissions", hasItem("drl.round.read")));

            ctx.mvc().perform(put(BASE + "/vai-tro/cv_ctsv/phan-he/DRL/quyen")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, tplEtagAfterPut)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissionCodes\":[\"drl.round.read\"],\"reason\":\"ETag cu truoc khi permissionActive doi\"}"))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));

            // Disable cv_ctsv role -> effectiveBreakdown.killSwitchedPermissions reports disabled template permissions
            MvcResult refreshedRolesRes = ctx.mvc().perform(get(BASE + "/vai-tro")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andReturn();
            String freshCvRoleEtag = null;
            for (JsonNode r : mapper.readTree(refreshedRolesRes.getResponse().getContentAsString())) {
                if ("cv_ctsv".equals(r.get("roleCode").asText())) {
                    freshCvRoleEtag = r.get("etag").asText();
                }
            }
            ctx.mvc().perform(patch(BASE + "/vai-tro/cv_ctsv/trang-thai")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, freshCvRoleEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Cong tac khan cap tat vai tro cv_ctsv\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false));

            ctx.mvc().perform(get(BASE + "/cap-quyen/" + cvGrantId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.effectiveBreakdown.killSwitchedPermissions", contains("drl.record.review", "drl.round.read")))
                    .andExpect(jsonPath("$.effectiveBreakdown.effectivePermissions", hasSize(0)));

            // 5. GET /nhat-ky enforces 90-day window even when 'to' is omitted, and reads atomic audit rows
            ctx.mvc().perform(get(BASE + "/nhat-ky?from=2020-01-01T00:00:00Z")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

            ctx.mvc().perform(get(BASE + "/nhat-ky?actorUserId=" + admin.userId() + "&size=20")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].actorDisplayName").value("Nguoi dung admin3bc-" + suffix))
                    .andExpect(jsonPath("$.items[0].actorUserId").value(Long.toString(admin.userId())))
                    .andExpect(jsonPath("$.page.totalElements").value(4))
                    .andExpect(jsonPath("$.items[*].action",
                            containsInAnyOrder(
                                    "ROLE_TEMPLATE_UPDATE",
                                    "PERMISSION_STATUS_UPDATE",
                                    "PERMISSION_STATUS_UPDATE",
                                    "ROLE_STATUS_UPDATE")));
        });

        assertCleanBaseline(verifyJdbc, catalogVersionBefore);
    }

    @Test
    void selfTogglingUsersManageDenyReturnsConsistentEmailAndEtag() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var jdbc = ctx.jdbc();
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            var admin = createVerifiedUser(jdbc, ctsvUserRoleId, ctx.issuer(), "selfdeny-" + suffix, true, false, true);
            long ownGrantId = insertCanonicalGrant(jdbc, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);

            String expectedEmail = "selfdeny-" + suffix + "@dut.udn.vn";
            String grantPath = BASE + "/cap-quyen/" + ownGrantId;
            MvcResult initialRes = ctx.mvc().perform(get(grantPath)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(expectedEmail))
                    .andReturn();
            String initialEtag = initialRes.getResponse().getHeader(HttpHeaders.ETAG);

            // 1. Admin denies ctsv.users.manage on own grant -> response must hide email and return matching ETag
            MvcResult deniedRes = ctx.mvc().perform(put(grantPath + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, initialEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[\"ctsv.users.manage\"],\"reason\":\"Tu chan users.manage\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").doesNotExist())
                    .andReturn();
            String etagAfterDeny = deniedRes.getResponse().getHeader(HttpHeaders.ETAG);

            // 2. Subsequent PUT using returned ETag immediately succeeds (no 412) and restores email + matching ETag
            MvcResult restoredRes = ctx.mvc().perform(put(grantPath + "/ngoai-le-chan")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                            .header(HttpHeaders.IF_MATCH, etagAfterDeny)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"deniedPermissionCodes\":[],\"reason\":\"Mo lai users.manage\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(expectedEmail))
                    .andReturn();
            String etagAfterRestore = restoredRes.getResponse().getHeader(HttpHeaders.ETAG);

            // 3. Returned ETag after restore matches fresh GET ETag (next write will not fail with 412)
            ctx.mvc().perform(get(grantPath)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, etagAfterRestore))
                    .andExpect(jsonPath("$.email").value(expectedEmail));
        });
    }
}
