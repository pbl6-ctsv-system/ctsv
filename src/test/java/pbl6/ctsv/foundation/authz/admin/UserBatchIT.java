package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.SavepointEnv;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.SyntheticUser;
import pbl6.ctsv.foundation.sync.JdbcFoundationSyncReadPort;
import pbl6.ctsv.foundation.sync.SyncLockProtocol;
import pbl6.ctsv.foundation.sync.SyncReadinessInspector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.RACE_REASON_PREFIX;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.assertCleanBaseline;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.cleanupRaceRows;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.count;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createAuthAccount;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createLiveAdminServices;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureStaff;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertDeny;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertUnboundStudent;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertVerifiedProfileLink;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.runConcurrent;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;
import static pbl6.ctsv.foundation.authz.admin.UserAdminIT.AUTH;
import static pbl6.ctsv.foundation.authz.admin.UserAdminIT.USERS;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserBatchIT {
    private static final String BATCH = USERS + "/hang-loat";
    private final ObjectMapper mapper = isoProblemMapper();
    private DataSource source;
    private long role;

    @BeforeAll
    void setup() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        role = new JdbcTemplate(source).queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'",
                Long.class);
    }

    private SyntheticUser manager(SavepointEnv ctx, String tag) {
        var actor = createVerifiedUser(ctx.jdbc(), role, ctx.issuer(), tag, true, false, true);
        insertCanonicalGrant(ctx.jdbc(), actor.userId(), "admin_ctsv", "CTSV");
        ctx.setActor(actor);
        return actor;
    }

    private JsonNode send(SavepointEnv ctx, String path, ObjectNode input, int expected) throws Exception {
        var response = ctx.mvc()
                .perform(post(BATCH + path).header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(input)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray());
    }

    private ObjectNode preview(String tab, String mode, long... ids) {
        var input = mapper.createObjectNode().put("tab", tab).put("passwordMode", mode).put("size", 100);
        var selection = input.putObject("selection");
        if (ids.length == 0) {
            selection.putObject("filters");
        } else {
            var items = selection.putArray("profileIds");
            for (long id : ids) {
                items.add(String.valueOf(id));
            }
        }
        return input;
    }

    private ObjectNode compact(ObjectNode input) {
        var copy = input.deepCopy().put("format", "compact");
        copy.remove(List.of("page", "size"));
        return copy;
    }

    private ObjectNode create(JsonNode rows, String tab, String mode) {
        var input = mapper.createObjectNode().put("tab", tab).put("passwordMode", mode).put("reason",
                "Batch synthetic test");
        var items = input.putArray("items");
        for (var row : rows) {
            if ("ELIGIBLE".equals(row.path("group").asText())) {
                items.addObject().put("profileId", row.get("profileId").asText()).put("etag", row.get("etag").asText())
                        .put("requestId", UUID.randomUUID().toString());
            }
        }
        return input;
    }

    private ObjectNode check(ObjectNode input) {
        var result = mapper.createObjectNode().put("tab", input.path("tab").asText());
        var items = result.putArray("items");
        input.get("items").forEach(item -> {
            ObjectNode copy = item.deepCopy();
            copy.remove("etag");
            items.add(copy);
        });
        return result;
    }

    @Test
    void previewPaginatesOneClassAndCodeProvisioningCommitsExactlyOneHundredPlusOne() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            manager(ctx, "batch-class");
            var db = ctx.jdbc();
            long sis = fixtureSource(db);
            long classId = db.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.lop_sinh_hoat(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                    VALUES ('TEST-101','Synthetic class',?,'test-class');
                    SELECT CAST(SCOPE_IDENTITY() AS bigint)
                    """, Long.class, sis);
            for (int i = 0; i < 102; i++) {
                var id = insertUnboundStudent(db, sis, "batch-" + i, "%09d".formatted(i + 1),
                        "Synthetic " + i);
                db.update("UPDATE dbo.sinh_vien SET trang_thai_hoc_tap_nguon='DANG_HOC',lop_hien_tai_id=? WHERE id=?",
                        i == 101 ? null : classId, id);
            }
            var input = preview("student", "PROFILE_CODE");
            ((ObjectNode) input.at("/selection/filters")).put("classId", String.valueOf(classId));
            var first = send(ctx, "/xem-truoc", input, 200);
            assertThat(first.get("total").asInt()).isEqualTo(101);
            assertThat(first.at("/counts/ELIGIBLE").asInt()).isEqualTo(101);
            assertThat(first.get("rows")).hasSize(100);
            assertThat(first.at("/page/hasNext").asBoolean()).isTrue();
            var last = send(ctx, "/xem-truoc", input.put("page", 1), 200);
            assertThat(last.get("rows")).hasSize(1);
            assertThat(last.at("/page/hasNext").asBoolean()).isFalse();
            assertThat(last.get("selectionVersion")).isEqualTo(first.get("selectionVersion"));
            assertThat(last.at("/rows/0/profileId").asLong()).isGreaterThan(first.at("/rows/99/profileId").asLong());
            var snapshot = send(ctx, "/xem-truoc", compact(input), 200);
            assertThat(snapshot.get("eligible")).hasSize(101);
            assertThat(snapshot.get("excluded")).isEmpty();
            assertThat(snapshot.get("selectionVersion")).isEqualTo(first.get("selectionVersion"));
            assertThat(snapshot.get("counts")).isEqualTo(first.get("counts"));
            assertThat(snapshot.at("/eligible/0").size()).isEqualTo(2);
            assertThat(snapshot.at("/eligible/100/etag")).isEqualTo(last.at("/rows/0/etag"));
            assertThat(snapshot.has("rows") || snapshot.has("page")).isFalse();
            for (String field : List.of("page", "size")) {
                send(ctx, "/xem-truoc", compact(input).put(field, 1), 400);
            }
            send(ctx, "/xem-truoc", compact(input).put("format", "other"), 400);
            long changed = first.at("/rows/0/profileId").asLong();
            db.update("UPDATE dbo.sinh_vien SET ho_ten='Edited' WHERE id=?", changed);
            assertThat(send(ctx, "/xem-truoc", input, 200).get("selectionVersion"))
                    .isNotEqualTo(first.get("selectionVersion"));
            db.update("UPDATE dbo.sinh_vien SET ho_ten='Synthetic 0' WHERE id=?", changed);
            var one = create(first.get("rows"), "student", "PROFILE_CODE");
            var two = create(last.get("rows"), "student", "PROFILE_CODE");
            var oversized = one.deepCopy();
            ((ArrayNode) oversized.get("items")).add(two.at("/items/0"));
            send(ctx, "", oversized, 400);
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.sinh_vien WHERE nguoi_dung_id IS NOT NULL")).isZero();
            var result = send(ctx, "", one, 200);
            assertThat(result.get("created").asInt()).isEqualTo(100);
            assertThat(result.get("results")).hasSize(100);
            assertThat(send(ctx, "", two, 200).get("created").asInt()).isOne();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.sinh_vien WHERE nguoi_dung_id IS NOT NULL")).isEqualTo(101);
            for (String code : List.of("000000001", "000000101")) {
                assertThat(ctx.auth().login(code, code)).isNotNull();
            }
            assertThat(send(ctx, "/doi-chieu", check(one), 200).get("results"))
                    .allMatch(r -> "RECORDED".equals(r.path("state").asText()));
        });
    }

    @Test
    void bothModesRespectStatusPrivacyAndSourceChangesAndDoNotChangeExistingPasswords() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var actor = manager(ctx, "batch-staff");
            var db = ctx.jdbc();
            long sis = fixtureSource(db);
            long a = fixtureStaff(db, sis, "00101", "0", null, null);
            long b = fixtureStaff(db, sis, "00102", "0", null, null);
            long c = fixtureStaff(db, sis, "00103", null, null, null);
            long d = fixtureStaff(db, sis, "00104", "0", "990", null);
            long e = fixtureStaff(db, sis, "00105", "0", null, null);
            long root = fixtureStaff(db, sis, "00106", "0", null, null);
            long conflict = fixtureStaff(db, sis, "00107", "0", null, null);
            long bad = fixtureStaff(db, sis, "00108", "0", null, null);
            db.update("UPDATE dbo.can_bo SET dia_chi_email='bad' WHERE id=?", conflict);
            db.update("UPDATE dbo.can_bo SET ma_cb=' ' WHERE id=?", bad);
            db.update("UPDATE dbo.can_bo SET dia_chi_email='only@example.org' WHERE id=?", a);
            var protectedId = createAuthAccount(db, role, "batch-root", false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro='AUTH_ADMIN'",
                    protectedId.toString());
            insertVerifiedProfileLink(db, actor.accountId(), protectedId, "DAOTAO", "staff",
                    "ext-00106");
            var input = preview("staff", "SHARED", a, b, c, d, e, root, conflict, bad);
            var page = send(ctx, "/xem-truoc", input, 200);
            assertThat(page.toString()).doesNotContain("only@example.org", "suggestedEmail", "batch-root");
            assertThat(page.get("total").asInt()).isEqualTo(8);
            assertThat(page.at("/counts/ELIGIBLE").asInt()).isEqualTo(3);
            assertThat(page.at("/counts/OUT_OF_SCOPE").asInt()).isEqualTo(2);
            for (String key : List.of("EXISTING", "MISSING_DATA", "CONFLICT")) {
                assertThat(page.at("/counts/" + key).asInt()).isOne();
            }
            assertThat(page.at("/rows/5").size()).isEqualTo(2);
            assertThat(page.at("/rows/5/group").asText()).isEqualTo("EXISTING");
            var snapshot = send(ctx, "/xem-truoc", compact(input), 200);
            assertThat(snapshot.get("counts")).isEqualTo(page.get("counts"));
            assertThat(snapshot.at("/excluded/2")).isEqualTo(page.at("/rows/5"));
            assertThat(snapshot.toString()).doesNotContain("only@example.org", "suggestedEmail", "batch-root", "status");
            var alternative = send(ctx, "/xem-truoc", input.put("passwordMode", "PROFILE_CODE"), 200);
            assertThat(alternative.get("counts")).isEqualTo(page.get("counts"));
            assertThat(alternative.get("selectionVersion")).isNotEqualTo(page.get("selectionVersion"));
            var cmd = create(page.get("rows"), "staff", "SHARED");
            send(ctx, "", cmd, 400);
            for (String invalid : List.of("", "  ", "x".repeat(1025))) {
                assertThat(send(ctx, "", cmd.put("sharedPassword", invalid), 400).at("/errors/0/field").asText())
                        .isEqualTo("sharedPassword");
            }
            var dupe = cmd.deepCopy().put("sharedPassword", "x");
            ((ArrayNode) dupe.get("items")).add(dupe.at("/items/0"));
            send(ctx, "", dupe, 400);
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.can_bo WHERE nguoi_dung_id IS NOT NULL")).isZero();
            db.update("UPDATE dbo.can_bo SET ma_cb='99999' WHERE id=?", b);
            db.update("UPDATE dbo.can_bo SET dang_hien_dien_nguon=0 WHERE id=?", e);
            var result = send(ctx, "", cmd.put("sharedPassword", "X"), 200);
            assertThat(result.get("created").asInt()).isOne();
            assertThat(result.get("skipped").asInt()).isEqualTo(2);
            assertThat(result.at("/results/1/code").asText()).isEqualTo("STALE_PROFILE");
            assertThat(result.at("/results/0/replayed").asBoolean()).isFalse();
            var id = result.at("/results/0/accountId").asText();
            var again = send(ctx, "", cmd.put("sharedPassword", "changed"), 200);
            assertThat(again.at("/results/0/replayed").asBoolean()).isTrue();
            assertThat(ctx.auth().login("00101", "X").accountId().toString()).isEqualTo(id);
            var different = send(ctx, "", cmd.put("reason", "Changed intent"), 200);
            assertThat(different.at("/results/0/code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
            var inquiry = check(cmd);
            assertThat(send(ctx, "/doi-chieu", inquiry, 200).at("/results/0/state").asText()).isEqualTo("RECORDED");
            manager(ctx, "batch-second");
            assertThat(send(ctx, "/doi-chieu", inquiry, 200).at("/results/0/state").asText()).isEqualTo("UNKNOWN");
            ctx.setActor(actor);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro='AUTH_ADMIN'", id);
            assertThat(send(ctx, "/doi-chieu", inquiry, 200).at("/results/0/state").asText()).isEqualTo("UNKNOWN");
        });
    }

    @Test
    void malformedSelectionCredentialsAndWrongTabAreRejectedBeforeAnyWrite() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            manager(ctx, "batch-invalid");
            var db = ctx.jdbc();
            var sis = fixtureSource(db);
            var id = fixtureStaff(db, sis, "01008", "0", null, null);
            var request = preview("staff", "PROFILE_CODE", id, id);
            var response = send(ctx, "/xem-truoc", request, 200);
            assertThat(response.get("total").asInt()).isOne();
            var cmd = create(response.get("rows"), "staff", "PROFILE_CODE");
            send(ctx, "", cmd.deepCopy().put("sharedPassword", "0"), 400);
            send(ctx, "", cmd.deepCopy().put("tab", "system"), 400);
            var wrong = preview("staff", "SHARED");
            ((ObjectNode) wrong.at("/selection/filters")).put("classId", "2");
            send(ctx, "/xem-truoc", wrong, 400);
            send(ctx, "/xem-truoc", request.put("sharedPassword", "0"), 400);
            send(ctx, "/doi-chieu", cmd, 400);
            var invalid = cmd.deepCopy();
            ((ArrayNode) invalid.get("items")).addObject().put("profileId", "18").put("requestId", "x").put("etag",
                    "q");
            assertThat(send(ctx, "", invalid, 400).at("/errors/0/field").asText()).isEqualTo("requestId");
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap='01008'")).isZero();
            var ok = send(ctx, "", cmd, 200);
            assertThat(ok.get("created").asInt()).isOne();
            assertThat(ctx.auth().login("01008", "01008")).isNotNull();
            var inquiry = check(cmd);
            var key = cmd.at("/items/0/requestId").asText();
            var mismatch = inquiry.deepCopy();
            ((ObjectNode) mismatch.at("/items/0")).put("profileId", "123456789");
            assertThat(send(ctx, "/doi-chieu", mismatch, 200).at("/results/0/state").asText()).isEqualTo("UNKNOWN");
            assertThat(send(ctx, "/doi-chieu", inquiry.deepCopy().put("tab", "student"), 200).at("/results/0/state")
                    .asText()).isEqualTo("UNKNOWN");
            db.update("""
                    UPDATE dbo.authz_idempotency_receipt SET created_at=DATEADD(day,-2,created_at),
                      expires_at=DATEADD(day,-2,expires_at) WHERE idempotency_key=?
                    """, key);
            var expired = send(ctx, "/doi-chieu", inquiry, 200).at("/results/0");
            assertThat(expired.get("state").asText()).isEqualTo("UNKNOWN");
            assertThat(expired.has("outcome")).isFalse();
        });
    }

    @Test
    void confirmedBatchStopsWhenSourceOrPermissionChangesAndCanBeReconciled() throws Exception {
        for (boolean gate : List.of(true, false)) {
            withSavepointRollback(source, mapper, true, ctx -> {
                var actor = manager(ctx, "batch-interrupt");
                var db = ctx.jdbc();
                var sis = fixtureSource(db);
                long first = fixtureStaff(db, sis, "01011", "0", null, null);
                long second = fixtureStaff(db, sis, "01012", "0", null, null);
                var cmd = create(
                        send(ctx, "/xem-truoc", preview("staff", "PROFILE_CODE", first, second), 200).get("rows"),
                        "staff", "PROFILE_CODE");
                var hits = new AtomicInteger();
                Mockito.doAnswer(call -> {
                    if (hits.incrementAndGet() == 3) {
                        if (gate) {
                            throw new AuthzException(503, "SYNC_IN_PROGRESS", "NONE", "Busy", "Busy");
                        }
                        long grant = db.queryForObject("SELECT id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",
                                Long.class, actor.userId());
                        insertDeny(db, grant, "ctsv.users.manage", actor.userId());
                    }
                    return call.callRealMethod();
                }).when(ctx.support()).source(Mockito.anySet());
                var failure = send(ctx, "", cmd, gate ? 503 : 403);
                assertThat(failure.get("errorCode").asText())
                        .isEqualTo(gate ? "SYNC_IN_PROGRESS" : "PERMISSION_REVOKED_OR_CHANGED");
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.can_bo WHERE nguoi_dung_id IS NOT NULL")).isOne();
                var reconciled = send(ctx, "/doi-chieu", check(cmd), 200);
                assertThat(reconciled.at("/results/0/state").asText()).isEqualTo("RECORDED");
                assertThat(reconciled.at("/results/1/state").asText()).isEqualTo("UNKNOWN");
                var grant = db.queryForObject("SELECT id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",
                        Long.class, actor.userId());
                insertDeny(db, grant, "ctsv.users.manage", actor.userId());
                send(ctx, "/doi-chieu", check(cmd), 403);
                send(ctx, "", cmd, 403);
                send(ctx, "/xem-truoc", preview("staff", "PROFILE_CODE"), 403);
            });
        }
    }

    @Test
    void perRowFailureRollsBackAuthAndContinuesWithNextProfile() throws Exception {
        withSavepointRollback(source, mapper, true, ctx -> {
            manager(ctx, "batch-failure");
            var db = ctx.jdbc();
            var sis = fixtureSource(db);
            long a = fixtureStaff(db, sis, "01021", "0", null, null);
            long b = fixtureStaff(db, sis, "01022", "0", null, null);
            long c = fixtureStaff(db, sis, "01023", "0", null, null);
            var cmd = create(send(ctx, "/xem-truoc", preview("staff", "SHARED", a, b, c), 200).get("rows"), "staff",
                    "SHARED");
            String sentinel = UUID.randomUUID().toString();
            cmd.put("sharedPassword", sentinel);
            Mockito.doThrow(UserAdminDtos.conflict()).doCallRealMethod().when(ctx.identityService()).insertIdentity(
                    Mockito.any(), Mockito.anyString(), Mockito.isNull(), Mockito.eq(b), Mockito.isNull());
            var result = send(ctx, "", cmd, 200);
            assertThat(result.toString()).doesNotContain(sentinel);
            assertThat(result.get("created").asInt()).isEqualTo(2);
            assertThat(result.get("failed").asInt()).isOne();
            assertThat(result.at("/results/1/code").asText()).isEqualTo("BUSINESS_STATE_CONFLICT");
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap='01022'")).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.LienKetHoSo WHERE DinhDanhNguon='ext-01022'")).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE response_body LIKE ?",
                    "%" + sentinel + "%")).isZero();
            var retry = send(ctx, "", cmd, 200);
            assertThat(retry.get("created").asInt()).isEqualTo(3);
            assertThat(retry.at("/results/0/replayed").asBoolean()).isTrue();
            assertThat(retry.at("/results/1/replayed").asBoolean()).isFalse();
            assertThat(count(db,
                    "SELECT COUNT(DISTINCT MatKhauHash) FROM dbo.TaiKhoan WHERE TenDangNhap IN ('01021','01022','01023')"))
                    .isEqualTo(3);
        });
    }

    @Test
    void twoConnectionsSerializeSameKeyAndDifferentAdministratorsWithoutChangingTheWinner() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var db = env.jdbc();
        var admin = new UserAdminService(db, env.auth().management(), env.support(), env.adminGuard(),
                env.identityService());
        var batch = new UserBatchService(admin);
        String token = UUID.randomUUID().toString().substring(0, 8);
        var accounts = new ArrayList<UUID>();
        var users = new ArrayList<Long>();
        var keys = new ArrayList<UUID>();
        var staffIds = new ArrayList<Long>();
        var hadSource = count(db, "SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma='DAOTAO'") > 0;
        long sis = fixtureSource(db);
        try {
            var actors = new ArrayList<SyntheticUser>();
            for (String prefix : List.of("one", "two")) {
                var actor = createVerifiedUser(db, role, env.auth().issuer(), prefix + token, true, false, true);
                accounts.add(actor.accountId());
                users.add(actor.userId());
                actors.add(actor);
                insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            }
            var a = actors.getFirst().session(1);
            var b = actors.getLast().session(1);
            for (boolean sameKey : List.of(false, true)) {
                String code = (sameKey ? "a" : "b") + token;
                long staff = fixtureStaff(db, sis, code, "0", null, null);
                staffIds.add(staff);
                var query = new UserAdminController(admin).query("staff", Map.of(), 0, 20);
                String tag = (String) batch.preview(a, query, Set.of(staff), "PROFILE_CODE").rows().getFirst()
                        .get("etag");
                var first = new UserAdminDtos.BatchItem(UUID.randomUUID(), staff, tag);
                var second = sameKey ? first : new UserAdminDtos.BatchItem(UUID.randomUUID(), staff, tag);
                keys.add(first.requestId());
                keys.add(second.requestId());
                var race = runConcurrent(
                        () -> batch.create(a, "staff", List.of(first), "PROFILE_CODE", null,
                                RACE_REASON_PREFIX + "same-profile"),
                        () -> batch.create(sameKey ? a : b, "staff", List.of(second), "PROFILE_CODE", null,
                                RACE_REASON_PREFIX + "same-profile"));
                assertThat(race.deadlockCount()).isZero();
                assertThat(race.failureErrorCodes()).isEmpty();
                var outcomes = race.successResults().stream().map(r -> r.results().getFirst()).toList();
                assertThat(outcomes).filteredOn(r -> "CREATED".equals(r.outcome()) && !r.replayed()).hasSize(1);
                if (sameKey) {
                    assertThat(outcomes).filteredOn(UserAdminDtos.Result::replayed).hasSize(1);
                } else {
                    assertThat(outcomes).filteredOn(r -> "SKIPPED".equals(r.outcome()) && "EXISTING".equals(r.code()))
                            .hasSize(1);
                }
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=?", code)).isOne();
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.LienKetHoSo WHERE DinhDanhNguon=?", "ext-" + code))
                        .isOne();
                assertThat(env.auth().login(code, code)).isNotNull();
            }
        } finally {
            for (var id : staffIds) {
                db.queryForList("""
                        SELECT ma_chu_the_dang_nhap FROM dbo.dinh_danh_dang_nhap b
                        JOIN dbo.can_bo c ON b.nguoi_dung_id=c.nguoi_dung_id WHERE c.id=?
                        """, String.class, id).stream().map(UUID::fromString).forEach(accounts::add);
            }
            cleanupRaceRows(db, keys, users, accounts);
            for (var id : staffIds) {
                db.update("DELETE dbo.can_bo WHERE id=? AND nguoi_dung_id IS NULL", id);
            }
            if (!hadSource) {
                db.update("DELETE dbo.he_thong_ngoai WHERE id=?", sis);
            }
        }
        assertCleanBaseline(db, null);
    }

    @Test
    void realSyncGateAndEpochAreCheckedAgainAfterPreviewOnASecondConnection() throws Exception {
        var env = createLiveAdminServices(source, mapper);
        var db = env.jdbc();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        var gate = new JdbcFoundationSyncReadPort(db, "DAOTAO", new SyncReadinessInspector());
        var support = new AuthzAdminSupport(db, env.auth().readPort(), env.authzService(), new AuthzAdminHttp(mapper),
                env.txManager(), env.auth().issuer(), gate);
        var admin = new UserAdminService(db, env.auth().management(), support, env.adminGuard(), env.identityService());
        var batch = new UserBatchService(admin);
        var hadSource = count(db, "SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma='DAOTAO'") > 0;
        long sis = fixtureSource(db);
        assertThat(count(db, "SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?", sis)).isZero();
        long staff = fixtureStaff(db, sis, "g" + tag, "0", null, null);
        var actor = createVerifiedUser(db, role, env.auth().issuer(), "gate" + tag, true, false, true);
        var epoch = UUID.randomUUID().toString();
        var next = UUID.randomUUID().toString();
        UUID key = UUID.randomUUID();
        try {
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            var q = new UserAdminController(admin).query("staff", Map.of(), 0, 20);
            assertThatThrownBy(() -> batch.preview(actor.session(1), q, Set.of(staff), "PROFILE_CODE"))
                    .isInstanceOfSatisfying(AuthzException.class,
                            e -> assertThat(e.errorCode()).isEqualTo("SYNC_BASELINE_REQUIRED"));
            for (String resource : List.of("staff", "units")) {
                db.update("""
                        INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,source_epoch,ct_version,dang_ghi_do,
                          thoi_diem_thanh_cong_cuoi) VALUES (?,?,?,50,0,SYSUTCDATETIME())
                        """, sis, resource, epoch);
            }
            var row = batch.preview(actor.session(1), q, Set.of(staff), "PROFILE_CODE").rows().getFirst();
            assertThat(row.get("group")).isEqualTo("ELIGIBLE");
            var items = List.of(new UserAdminDtos.BatchItem(key, staff, (String) row.get("etag")));
            try (var writer = source.getConnection()) {
                writer.setAutoCommit(false);
                try {
                    SyncLockProtocol.acquireReadGateExclusive(writer, sis, 500);
                    assertThatThrownBy(() -> batch.create(actor.session(1), "staff", items, "PROFILE_CODE", null,
                            RACE_REASON_PREFIX + "gate")).isInstanceOfSatisfying(AuthzException.class,
                                    e -> assertThat(e.errorCode()).isEqualTo("SYNC_IN_PROGRESS"));
                } finally {
                    writer.rollback();
                }
            }
            db.update(
                    "UPDATE dbo.dong_bo_trang_thai SET source_epoch=? WHERE he_thong_nguon_id=? AND tai_nguyen='units'",
                    next, sis);
            var stale = List.of(new UserAdminDtos.BatchItem(key, staff, "stale"));
            assertThatThrownBy(() -> batch.create(actor.session(1), "staff", stale, "PROFILE_CODE", null,
                    RACE_REASON_PREFIX + "gate")).isInstanceOfSatisfying(AuthzException.class,
                            e -> assertThat(e.errorCode()).isEqualTo("SYNC_EPOCH_MISMATCH"));
            db.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch=? WHERE he_thong_nguon_id=? AND source_epoch=?",
                    next, sis, epoch);
            assertThat(batch.create(actor.session(1), "staff", items, "PROFILE_CODE", null, RACE_REASON_PREFIX + "gate")
                    .results().getFirst().code()).isEqualTo("STALE_PROFILE");
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=?", "g" + tag)).isZero();
        } finally {
            db.update("DELETE dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND source_epoch IN (?,?)", sis, epoch,
                    next);
            cleanupRaceRows(db, List.of(key), List.of(actor.userId()), List.of(actor.accountId()));
            db.update("DELETE dbo.can_bo WHERE id=? AND nguoi_dung_id IS NULL", staff);
            if (!hadSource) {
                db.update("DELETE dbo.he_thong_ngoai WHERE id=?", sis);
            }
        }
        assertCleanBaseline(db, null);
    }

    @Test
    void batchRejectsInvalidOrRepeatedIdsBeforeWritingEvenOneRow() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            manager(ctx, "batch-ids");
            var db = ctx.jdbc();
            var sis = fixtureSource(db);
            var first = fixtureStaff(db, sis, "02111", "0", null, null);
            var second = fixtureStaff(db, sis, "02112", "0", null, null);
            var rows = send(ctx, "/xem-truoc", preview("staff", "PROFILE_CODE", first, second), 200).get("rows");
            var cmd = create(rows, "staff", "PROFILE_CODE");
            for (var field : List.of("profileId", "requestId")) {
                var duplicate = cmd.deepCopy();
                ((ObjectNode) duplicate.at("/items/1")).put(field, cmd.at("/items/0/" + field).asText());
                send(ctx, "", duplicate, 400);
                send(ctx, "/doi-chieu", check(duplicate), 400);
            }
            var invalid = cmd.deepCopy();
            ((ObjectNode) invalid.at("/items/1")).put("requestId", "\0" + UUID.randomUUID());
            send(ctx, "/doi-chieu", check(invalid), 400);
            send(ctx, "", invalid, 400);
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.can_bo WHERE nguoi_dung_id IS NOT NULL")).isZero();
        });
    }

    @Test
    void duplicateSourceEmailAcrossPagesAndNonBreakingSpacesAreNeverEligible() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            manager(ctx, "batch-email");
            var db = ctx.jdbc();
            var sis = fixtureSource(db);
            var first = fixtureStaff(db, sis, "02121", "0", null, null);
            var second = fixtureStaff(db, sis, "02122", "0", null, null);
            var bad = fixtureStaff(db, sis, "02123", "0", null, null);
            db.update("UPDATE dbo.can_bo SET dia_chi_email=' A@example.org ' WHERE id=?", first);
            db.update("UPDATE dbo.can_bo SET dia_chi_email='a@example.org' WHERE id=?", second);
            db.update("UPDATE dbo.can_bo SET ma_cb=NCHAR(160)+NCHAR(8239) WHERE id=?", bad);
            for (var mode : List.of("PROFILE_CODE", "SHARED")) {
                var input = preview("staff", mode, second, bad, first).put("size", 1);
                var snapshot = send(ctx, "/xem-truoc", compact(input), 200);
                assertThat(snapshot.get("eligible")).isEmpty();
                assertThat(snapshot.get("excluded")).hasSize(3);
                assertThat(snapshot.at("/excluded/0/issues/0").asText()).isEqualTo("EMAIL_CONFLICT");
                assertThat(snapshot.at("/excluded/1/issues/0").asText()).isEqualTo("EMAIL_CONFLICT");
                for (int i = 0; i < 3; i++) {
                    var page = send(ctx, "/xem-truoc", input.put("page", i), 200);
                    assertThat(page.at("/counts/CONFLICT").asInt()).isEqualTo(2);
                    assertThat(page.at("/counts/MISSING_DATA").asInt()).isOne();
                    assertThat(page.at("/rows/0/issues/0").asText())
                            .isEqualTo(i == 2 ? "MISSING_CODE" : "EMAIL_CONFLICT");
                }
                assertThat(send(ctx, "/xem-truoc", preview("staff", mode, first), 200).at("/counts/ELIGIBLE").asInt())
                        .isOne();
            }
        });
    }

    @Test
    void malformedBindingOnlyHidesTheAffectedReceipt() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            manager(ctx, "batch-binding");
            var db = ctx.jdbc();
            var sis = fixtureSource(db);
            var first = fixtureStaff(db, sis, "02131", "0", null, null);
            var second = fixtureStaff(db, sis, "02132", "0", null, null);
            var rows = send(ctx, "/xem-truoc", preview("staff", "PROFILE_CODE", first, second), 200).get("rows");
            var cmd = create(rows, "staff", "PROFILE_CODE");
            assertThat(send(ctx, "", cmd, 200).get("created").asInt()).isEqualTo(2);
            db.update("""
                    UPDATE dbo.dinh_danh_dang_nhap SET ma_chu_the_dang_nhap=ma_chu_the_dang_nhap+' '
                    WHERE nguoi_dung_id=(SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=?)
                    """, first);
            var result = send(ctx, "/doi-chieu", check(cmd), 200);
            assertThat(result.at("/results/0/state").asText()).isEqualTo("UNKNOWN");
            assertThat(result.at("/results/0").has("outcome")).isFalse();
            assertThat(result.at("/results/1/state").asText()).isEqualTo("RECORDED");
        });
    }
}
