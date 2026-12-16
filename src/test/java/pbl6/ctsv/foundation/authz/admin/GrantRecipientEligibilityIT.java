package pbl6.ctsv.foundation.authz.admin;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.BASE;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.count;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureGrantUnit;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureStaff;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GrantRecipientEligibilityIT {

    private DataSource source;
    private long ctsvUserRole;

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        ctsvUserRole = new JdbcTemplate(source).queryForObject(
                "SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'", Long.class);
    }

    @Test
    void directGrantRejectsSpecialistOutsideCtsvEvenWithMatchingRawDepartmentCode() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, ctsvUserRole, ctx.issuer(), "eligible-admin", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);

            long sourceId = fixtureSource(db);
            long otherUnit = fixtureGrantUnit(db, sourceId, "121");
            long outside = addStaffIdentity(ctx, sourceId, otherUnit, "eligibility-outside", "0", "120", null, null);

            ctx.mvc().perform(grant(outside, "cv_ctsv", "DRL", dbUtcNow(db).minusSeconds(15), ""))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_RECIPIENT_INELIGIBLE"));
        });
    }

    @Test
    void specialistWithUnknownRetirementIsSelectableButNeedsExplicitBooleanConfirmation() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), ctx -> {
            var db = ctx.jdbc();
            setAdmin(ctx, "confirm");
            long sourceId = fixtureSource(db);
            long ctsv = fixtureGrantUnit(db, sourceId, "120");
            long working = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-working", "0", "120", null, null);
            long unknown = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-unknown", "  ", "120", null, null);
            Instant start = dbUtcNow(db).minusSeconds(15);

            for (String module : List.of("DRL", "HOC_BONG")) {
                ctx.mvc().perform(picker("cv_ctsv", module).param("userId", Long.toString(working)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[*].userId", contains(Long.toString(working))))
                        .andExpect(jsonPath("$.items[0].employmentConfirmationRequired").value(false));
                ctx.mvc().perform(picker("cv_ctsv", module).param("userId", Long.toString(unknown)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[*].userId", contains(Long.toString(unknown))))
                        .andExpect(jsonPath("$.items[0].employmentConfirmationRequired").value(true));
                ctx.mvc().perform(grant(working, "cv_ctsv", module, start, ""))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.moduleCode").value(module));
                ctx.mvc().perform(grant(unknown, "cv_ctsv", module, start, ""))
                        .andExpect(status().isUnprocessableEntity())
                        .andExpect(jsonPath("$.errorCode").value("EMPLOYMENT_CONFIRMATION_REQUIRED"));
                ctx.mvc().perform(grant(unknown, "cv_ctsv", module, start, ",\"confirmEmployment\":false"))
                        .andExpect(status().isUnprocessableEntity())
                        .andExpect(jsonPath("$.errorCode").value("EMPLOYMENT_CONFIRMATION_REQUIRED"));
                ctx.mvc().perform(grant(unknown, "cv_ctsv", module, start, ",\"confirmEmployment\":\"true\""))
                        .andExpect(status().isBadRequest());
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=? AND ma_phan_he=?",
                        unknown, module)).isZero();
                ctx.mvc().perform(grant(unknown, "cv_ctsv", module, start, ",\"confirmEmployment\":true"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.moduleCode").value(module));
                assertThat(db.queryForObject("""
                        SELECT JSON_VALUE(a.after_snapshot, '$.employmentConfirmed')
                        FROM dbo.nhat_ky_phan_quyen a JOIN dbo.phan_quyen_nguoi_dung g ON a.target_id=CONVERT(nvarchar(128),g.id)
                        WHERE a.target_type=N'GRANT' AND g.nguoi_dung_id=? AND g.ma_phan_he=?
                        """, String.class, unknown, module)).isEqualTo("true");
            }
        });
    }

    @Test
    void exclusionFlagsHideSpecialistsAndBlockDirectRequestsEvenWhenEmploymentIsConfirmed() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), ctx -> {
            var db = ctx.jdbc();
            setAdmin(ctx, "excluded");
            long sourceId = fixtureSource(db);
            long ctsv = fixtureGrantUnit(db, sourceId, "120");
            long retired = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-retired", "1", "120", null, null);
            long ended = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-ended", "0", "120", "1", null);
            long archived = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-archived", "0", "990", null, null);
            Instant start = dbUtcNow(db).minusSeconds(15);

            for (long target : List.of(retired, ended, archived)) {
                ctx.mvc().perform(picker("cv_ctsv", "HOC_BONG").param("userId", Long.toString(target)))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
                ctx.mvc().perform(grant(target, "cv_ctsv", "HOC_BONG", start, ",\"confirmEmployment\":true"))
                        .andExpect(status().isUnprocessableEntity())
                        .andExpect(jsonPath("$.errorCode").value("GRANT_RECIPIENT_INELIGIBLE"));
            }
        });
    }

    @Test
    void deputyPickerFiltersBeforePagingAndGrantRechecksExactTitleAndUnitForBothModules() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), ctx -> {
            var db = ctx.jdbc();
            setAdmin(ctx, "deputy");
            long sourceId = fixtureSource(db);
            long ctsv = fixtureGrantUnit(db, sourceId, "120");
            long otherUnit = fixtureGrantUnit(db, sourceId, "121");
            long noTitle = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-deputy-a", "0", "120", null, null);
            long wrongTitle = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-deputy-b", "0", "120", null, "CV1203");
            long wrongCase = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-deputy-c", "0", "120", null, "cv1204");
            long wrongUnit = addStaffIdentity(ctx, sourceId, otherUnit, "eligibility-deputy-d", "0", "120", null, "CV1204");
            long deputy = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-deputy-e", "0", "120", null, "CV1204");
            Instant start = dbUtcNow(db).minusSeconds(15);

            for (String module : List.of("DRL", "HOC_BONG")) {
                ctx.mvc().perform(picker("pho_truong_phong", module)
                                .param("keyword", "Nguoi dung eligibility-deputy-").param("size", "1"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalElements").value(1))
                        .andExpect(jsonPath("$.items[*].userId", contains(Long.toString(deputy))))
                        .andExpect(jsonPath("$.items[0].employmentConfirmationRequired").value(false));
                for (long target : List.of(noTitle, wrongTitle, wrongCase, wrongUnit)) {
                    ctx.mvc().perform(grant(target, "pho_truong_phong", module, start, ""))
                            .andExpect(status().isUnprocessableEntity())
                            .andExpect(jsonPath("$.errorCode").value("GRANT_RECIPIENT_INELIGIBLE"));
                }
                ctx.mvc().perform(grant(deputy, "pho_truong_phong", module, start, ""))
                        .andExpect(status().isCreated()).andExpect(jsonPath("$.moduleCode").value(module));
            }
        });
    }

    @Test
    void directGrantRejectsPreviouslyListedDeputyAfterTheirCurrentUnitChanges() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), ctx -> {
            var db = ctx.jdbc();
            setAdmin(ctx, "moved");
            long sourceId = fixtureSource(db);
            long ctsv = fixtureGrantUnit(db, sourceId, "120");
            long otherUnit = fixtureGrantUnit(db, sourceId, "121");
            long target = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-moved", "0", "120", null, "CV1204");
            ctx.mvc().perform(picker("pho_truong_phong", "DRL").param("userId", Long.toString(target)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].userId", contains(Long.toString(target))));

            db.update("UPDATE dbo.can_bo SET don_vi_nguon_id=? WHERE nguoi_dung_id=?", otherUnit, target);

            ctx.mvc().perform(grant(target, "pho_truong_phong", "DRL", dbUtcNow(db).minusSeconds(15), ""))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("GRANT_RECIPIENT_INELIGIBLE"));
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?", target)).isZero();
        });
    }

    @Test
    void committedGrantCanReplayWhenStaffMovesAndSyncGateIsUnavailable() throws Exception {
        withSavepointRollback(source, isoProblemMapper(), true, ctx -> {
            var db = ctx.jdbc();
            setAdmin(ctx, "replay");
            long sourceId = fixtureSource(db);
            long ctsv = fixtureGrantUnit(db, sourceId, "120");
            long otherUnit = fixtureGrantUnit(db, sourceId, "121");
            long target = addStaffIdentity(ctx, sourceId, ctsv, "eligibility-replay", "0", "120", null, "CV1204");
            Instant start = dbUtcNow(db).minusSeconds(15);
            UUID key = UUID.randomUUID();
            var created = ctx.mvc().perform(grant(target, "pho_truong_phong", "DRL", start, "", key))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotency-Replayed", "false"))
                    .andReturn().getResponse();

            db.update("UPDATE dbo.can_bo SET don_vi_nguon_id=? WHERE nguoi_dung_id=?", otherUnit, target);
            Mockito.doThrow(new AuthzException(503, "SYNC_IN_PROGRESS", "NONE", "Busy", "Sync in progress"))
                    .when(ctx.support()).source(Set.of("units", "staff"));

            ctx.mvc().perform(grant(target, "pho_truong_phong", "DRL", start, "", key))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(header().string(HttpHeaders.LOCATION, created.getHeader(HttpHeaders.LOCATION)))
                    .andExpect(content().json(created.getContentAsString()));
            ctx.mvc().perform(grant(target, "pho_truong_phong", "DRL", start, ""))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?", target))
                    .isEqualTo(1);
        });
    }

    private void setAdmin(AuthzAdminItSupport.SavepointEnv ctx, String tag) {
        var actor = createVerifiedUser(ctx.jdbc(), ctsvUserRole, ctx.issuer(),
                "eligibility-admin-" + tag, true, false, true);
        insertCanonicalGrant(ctx.jdbc(), actor.userId(), "admin_ctsv", "CTSV");
        ctx.setActor(actor);
    }

    private static MockHttpServletRequestBuilder picker(String role, String module) {
        return get(BASE + "/nguoi-dung").param("roleCode", role).param("moduleCode", module)
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token");
    }

    private long addStaffIdentity(AuthzAdminItSupport.SavepointEnv ctx, long sourceId, long unitId,
            String key, String retired, String legacyDepartment, String ended, String position) {
        var db = ctx.jdbc();
        var identity = createVerifiedUser(db, ctsvUserRole, ctx.issuer(), key, true, false, true);
        long staff = fixtureStaff(db, sourceId, key, retired, legacyDepartment, ended);
        db.update("UPDATE dbo.can_bo SET nguoi_dung_id=?, don_vi_nguon_id=?, ma_chuc_vu_nguon=? WHERE id=?",
                identity.userId(), unitId, position, staff);
        return identity.userId();
    }

    private static MockHttpServletRequestBuilder grant(long userId, String role, String module, Instant start,
            String extraFields) {
        return grant(userId, role, module, start, extraFields, UUID.randomUUID());
    }

    private static MockHttpServletRequestBuilder grant(long userId, String role, String module, Instant start,
            String extraFields, UUID key) {
        return post(BASE + "/cap-quyen")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"userId":"%d","roleCode":"%s","moduleCode":"%s","effectiveFrom":"%s",
                         "reason":"SYNTHETIC AUTHZ recipient eligibility"%s}
                        """.formatted(userId, role, module, start, extraFields));
    }
}
