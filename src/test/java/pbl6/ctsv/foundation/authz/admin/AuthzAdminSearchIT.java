package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.BASE;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createAuthAccount;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureCtsvEmployment;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureGrantUnit;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertDeny;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertUnboundStudent;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertVerifiedProfileLink;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzAdminSearchIT {
    private static final String AUTH = "Bearer valid-token";
    private static final String AUDIT = BASE + "/nhat-ky";
    private static final String PEOPLE = BASE + "/nguoi-dung";
    private final ObjectMapper mapper = isoProblemMapper();
    private DataSource source;
    private long loginRole;

    @BeforeAll
    void prepare() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        loginRole = new JdbcTemplate(source).queryForObject(
                "SELECT ID FROM dbo.VaiTro WHERE MaVaiTro = N'CTSV_USER'", Long.class);
    }

    @Test
    void roleCatalogOptionReturnsTheSameTemplatesAndStrongEtagsAsIndividualReads() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "template-bulk", true, false, true);
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            String path = BASE + "/vai-tro";
            ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].templates").doesNotHaveJsonPath());
            var response = ctx.mvc().perform(get(path).param("includeTemplates", "true")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].templates").isArray())
                    .andReturn().getResponse();
            var roles = mapper.readTree(response.getContentAsByteArray());
            assertThat(roles.size()).isEqualTo(8);
            for (var role : roles) {
                var roleCode = role.get("roleCode").asText();
                var modules = role.get("supportedModuleCodes");
                var templates = role.get("templates");
                assertThat(templates.size()).isEqualTo(modules.size());
                assertThat(templates.size()).isEqualTo(roleCode.equals("admin_ctsv") ? 1 : 4);
                for (int i = 0; i < modules.size(); i++) {
                    var template = templates.get(i);
                    var detail = ctx.mvc().perform(get(path + "/{role}/phan-he/{module}/quyen",
                                    roleCode, modules.get(i).asText()).header(HttpHeaders.AUTHORIZATION, AUTH))
                            .andExpect(status().isOk()).andReturn().getResponse();
                    assertThat(template.get("etag").asText()).isEqualTo(detail.getHeader(HttpHeaders.ETAG));
                    assertThat(template).isEqualTo(mapper.readTree(detail.getContentAsByteArray()));
                }
            }
            ctx.mvc().perform(get(path).param("includeTemplates", "x").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("includeTemplates"));
            var member = createVerifiedUser(db, loginRole, ctx.issuer(), "template-member", true, false, true);
            ctx.setActor(member);
            ctx.mvc().perform(get(path).param("includeTemplates", "true").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void classLookupHonorsFacultyBeforePagingAndWhenRestoringASelectedClass() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "class-admin", true, false, true);
            long grant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            long sis = fixtureSource(db);
            long facultyA = fixtureGrantUnit(db, sis, "FA");
            long facultyB = fixtureGrantUnit(db, sis, "FB");
            db.update("""
                    INSERT dbo.lop_sinh_hoat(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,
                                             dang_hien_dien_nguon,khoa_quan_ly_id)
                    VALUES ('A10',N'Lớp 10',?,'a10',1,?),('A11',N'Lớp cũ',?,'a11',0,?),('B10',N'Lớp 10',?,'b10',1,?)
                    """, sis, facultyA, sis, facultyB, sis, facultyB);
            String path = AuthzAdminHttp.USERS_PATH + "/bo-loc";
            String selected = Long.toString(facultyB);
            var result = ctx.mvc().perform(get(path).param("kind", "classes").param("keyword", "Lớp")
                            .param("facultyId", selected).param("size", "1").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("B10"))
                    .andExpect(jsonPath("$.page.hasNext").value(false)).andReturn().getResponse();
            String id = mapper.readTree(result.getContentAsByteArray()).at("/items/0/id").asText();
            ctx.mvc().perform(get(path).param("kind", "classes").param("id", id).param("facultyId", selected)
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("B10"));
            ctx.mvc().perform(get(path).param("kind", "classes").param("id", id).param("facultyId", Long.toString(facultyA))
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            db.update("UPDATE dbo.don_vi SET dang_hien_dien_nguon=0 WHERE id=?", facultyB);
            ctx.mvc().perform(get(path).param("kind", "classes").param("facultyId", selected)
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            for (var query : List.of("kind=units&facultyId=1", "kind=cohorts&facultyId=1", "kind=classes&facultyId=0")) {
                ctx.mvc().perform(get(path + "?" + query).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest());
            }
            insertDeny(db, grant, "ctsv.users.manage", admin.userId());
            ctx.mvc().perform(get(path).param("kind", "classes").param("facultyId", selected)
                            .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isForbidden());
        });
    }

    @Test
    void profileStatusPagesKeepPendingClaimsAndRejectCollationOnlyMatches() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "pending-page-admin", true, false, true);
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            long sis = fixtureSource(db);
            long pending = insertUnboundStudent(db, sis, "pending-page-exact", "PENDING-PAGE-30", "Synthetic pending");
            long caseOnly = insertUnboundStudent(db, sis, "pending-page-case", "PENDING-PAGE-10", "Synthetic case");
            long ordinary = insertUnboundStudent(db, sis, "pending-page-ordinary", "PENDING-PAGE-20", "Synthetic ordinary");
            var account = createAuthAccount(db, loginRole, "pending-page-exact", true, true);
            var differentCase = createAuthAccount(db, loginRole, "pending-page-case", true, true);
            insertVerifiedProfileLink(db, admin.accountId(), account, "DAOTAO", "student", "pending-page-exact");
            insertVerifiedProfileLink(db, admin.accountId(), differentCase, "DAOTAO", "student", "PENDING-PAGE-CASE");
            long classId = db.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.lop_sinh_hoat(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon)
                    VALUES ('PENDING-PAGE',N'Synthetic class',?,'pending-page-class',1);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint)
                    """, Long.class, sis);
            db.update("UPDATE dbo.sinh_vien SET lop_hien_tai_id=? WHERE id IN (?,?,?)", classId, pending, caseOnly, ordinary);
            for (int page = 0; page < 2; page++) {
                ctx.mvc().perform(get(AuthzAdminHttp.USERS_PATH).param("tab", "student").param("status", "NO_ACCOUNT")
                                .param("classId", Long.toString(classId)).param("page", Integer.toString(page))
                                .param("size", "1").header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(0))
                        .andExpect(jsonPath("$.counts.INCOMPLETE").value(1))
                        .andExpect(jsonPath("$.counts.NO_ACCOUNT").value(2))
                        .andExpect(jsonPath("$.page.hasNext").value(page == 0))
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.items[0].profileId").value(Long.toString(page == 0 ? caseOnly : ordinary)))
                        .andExpect(jsonPath("$.items[0].status").value("NO_ACCOUNT"));
            }
            ctx.mvc().perform(get(AuthzAdminHttp.USERS_PATH).param("tab", "student").param("status", "INCOMPLETE")
                            .param("classId", Long.toString(classId)).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.INCOMPLETE").value(1))
                    .andExpect(jsonPath("$.counts.NO_ACCOUNT").value(2)).andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].profileId").value(Long.toString(pending)))
                    .andExpect(jsonPath("$.items[0].accountId").value(account.toString()))
                    .andExpect(jsonPath("$.items[0].status").value("INCOMPLETE"));
        });
    }

    @Test
    void auditSearchCombinesLiteralKeywordsAndActionBeforeCountingAndPaging() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "search-actor", true, false, true);
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            for (String id : List.of("72", "73", "74", "75")) {
                ctx.support().insertAudit(admin.userId(), "GRANT", id, id.equals("74") ? "GRANT_REVOKE" : "GRANT_CREATE",
                        null, Map.of("grantId", id), id.equals("75") ? "Tra cứu XYZ" : "Tra cứu %_[~ nội bộ", null);
            }
            String actor = Long.toString(admin.userId());
            ctx.mvc().perform(get(AUDIT).param("actorUserId", actor).param("action", "GRANT_CREATE")
                            .param("keyword", " %_[~ ").param("page", "1").param("size", "1")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.page.totalPages").value(2))
                    .andExpect(jsonPath("$.items[0].targetId").value("72"));
            for (String term : List.of("search-actor", "REVOKE", "74", "nội bộ")) {
                ctx.mvc().perform(get(AUDIT).param("actorUserId", actor).param("action", "GRANT_REVOKE")
                                .param("keyword", term).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalElements").value(1))
                        .andExpect(jsonPath("$.items[0].targetId").value("74"));
            }
            for (String field : List.of("action", "keyword")) {
                ctx.mvc().perform(get(AUDIT).param(field, field.equals("action") ? "UNSUPPORTED" : "x".repeat(513))
                                .header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.errors[0].field").value(field));
            }
        });
    }

    @Test
    void auditSearchAndCountsNeverMatchHiddenAccountRowsOrLegacyIdentitySnapshots() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "search-audit", true, false, true);
            long grant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            var member = createVerifiedUser(db, loginRole, ctx.issuer(), "search-member", true, false, true);
            var root = createVerifiedUser(db, loginRole, ctx.issuer(), "search-root", true, false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",
                    root.accountId().toString());
            ctx.setActor(admin);
            for (var target : List.of(member, root)) {
                ctx.support().insertAudit(admin.userId(), "ACCOUNT", target.accountId().toString(), "PASSWORD_RESET",
                        null, Map.of("active", true), "Xử lý tài khoản " + target.username(), null);
            }
            ctx.support().insertAudit(admin.userId(), "IDENTITY", Long.toString(member.userId()), "IDENTITY_UPDATE",
                    null, Map.of("email", "hidden-needle@example.invalid"), "Cập nhật hồ sơ", null);
            String actor = Long.toString(admin.userId());
            for (String term : List.of("hidden-needle", "search-root", root.accountId().toString())) {
                ctx.mvc().perform(get(AUDIT).param("actorUserId", actor).param("keyword", term)
                                .header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalElements").value(0))
                        .andExpect(jsonPath("$.items").isEmpty());
            }
            ctx.mvc().perform(get(AUDIT).param("actorUserId", actor).param("keyword", "search-member")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1));
            insertDeny(db, grant, "ctsv.users.manage", admin.userId());
            ctx.mvc().perform(get(AUDIT).param("actorUserId", actor).param("action", "PASSWORD_RESET")
                            .param("keyword", "search-member").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
            ctx.setActor(member);
            ctx.mvc().perform(get(AUDIT).param("action", "INVALID").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void peopleListSummarizesAllActiveGrantsOnThePageWithoutExpandingTheEligibilityPicker() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "summary-admin", true, false, true);
            long adminGrant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            insertDeny(db, adminGrant, "ctsv.users.manage", admin.userId());
            ctx.setActor(admin);
            var staff = createVerifiedUser(db, loginRole, ctx.issuer(), "summary-a", true, true, true);
            var other = createVerifiedUser(db, loginRole, ctx.issuer(), "summary-b", true, true, true);
            fixtureCtsvEmployment(db, staff, fixtureGrantUnit(db, fixtureSource(db), "120"), null);
            insertCanonicalGrant(db, staff.userId(), "cv_ctsv", "DRL");
            insertCanonicalGrant(db, staff.userId(), "pho_truong_phong", "HOC_BONG");
            insertCanonicalGrant(db, staff.userId(), "cv_ctsv", "MGHP", dbUtcNow(db).minusSeconds(5));
            long scheduled = insertCanonicalGrant(db, other.userId(), "cv_ctsv", "SHCN");
            db.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu=DATEADD(day,1,SYSUTCDATETIME()) WHERE id=?",
                    scheduled);

            var response = ctx.mvc().perform(get(PEOPLE).param("profileType", "staff")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.items[0].activeGrants.length()").value(2))
                    .andExpect(jsonPath("$.items[0].activeGrants[0].roleCode").value("cv_ctsv"))
                    .andExpect(jsonPath("$.items[0].activeGrants[0].roleName")
                            .value(db.queryForObject("SELECT ten FROM dbo.vai_tro WHERE ma='cv_ctsv'", String.class)))
                    .andExpect(jsonPath("$.items[0].activeGrants[0].moduleCode").value("DRL"))
                    .andExpect(jsonPath("$.items[0].activeGrants[1].roleCode").value("pho_truong_phong"))
                    .andExpect(jsonPath("$.items[0].activeGrants[1].moduleCode").value("HOC_BONG"))
                    .andExpect(jsonPath("$.items[0].email").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].accountIds").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[1].activeGrants").isArray())
                    .andExpect(jsonPath("$.items[1].activeGrants").isEmpty()).andReturn().getResponse();
            var grants = mapper.readTree(response.getContentAsByteArray()).at("/items/0/activeGrants");
            for (var row : grants) {
                assertThat(row.size()).isEqualTo(3);
            }
            var filtered = ctx.mvc().perform(get(PEOPLE).param("grantRoleCode", "cv_ctsv")
                            .param("grantModuleCode", "DRL").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andReturn().getResponse();
            assertThat(mapper.readTree(filtered.getContentAsByteArray()).at("/items/0/activeGrants")).isEqualTo(grants);
            ctx.mvc().perform(get(PEOPLE).param("roleCode", "cv_ctsv").param("moduleCode", "DRL")
                            .param("userId", Long.toString(staff.userId())).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].employmentConfirmationRequired").value(false))
                    .andExpect(jsonPath("$.items[0].activeGrants").doesNotHaveJsonPath());
        });
    }

    @Test
    void peopleFilterRequiresOneMatchingActiveGrantWithoutDuplicatingPeople() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "filter-admin", true, false, true);
            long adminGrant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            var first = createVerifiedUser(db, loginRole, ctx.issuer(), "filter-a", true, true, true);
            var second = createVerifiedUser(db, loginRole, ctx.issuer(), "filter-b", true, true, true);
            var ended = createVerifiedUser(db, loginRole, ctx.issuer(), "filter-c", true, true, true);
            var scheduled = createVerifiedUser(db, loginRole, ctx.issuer(), "filter-d", true, true, true);
            insertCanonicalGrant(db, first.userId(), "cv_ctsv", "DRL");
            insertCanonicalGrant(db, first.userId(), "pho_truong_phong", "HOC_BONG");
            insertCanonicalGrant(db, second.userId(), "cv_ctsv", "HOC_BONG");
            insertCanonicalGrant(db, ended.userId(), "cv_ctsv", "DRL", dbUtcNow(db).minusSeconds(5));
            long futureId = insertCanonicalGrant(db, scheduled.userId(), "cv_ctsv", "DRL");
            db.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu = DATEADD(day, 1, SYSUTCDATETIME()) WHERE id=?",
                    futureId);

            ctx.mvc().perform(get(PEOPLE).param("active", "true").param("profileType", "staff")
                            .param("hasActiveGrant", "true").param("page", "1").param("size", "1")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.items[0].userId").value(Long.toString(second.userId())));
            ctx.mvc().perform(get(PEOPLE).param("profileType", "staff").param("hasActiveGrant", "false")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.items[0].userId").value(Long.toString(ended.userId())))
                    .andExpect(jsonPath("$.items[1].userId").value(Long.toString(scheduled.userId())));
            for (String field : List.of("grantRoleCode", "grantModuleCode")) {
                ctx.mvc().perform(get(PEOPLE).param(field, field.equals("grantRoleCode") ? "cv_ctsv" : "HOC_BONG")
                                .header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2));
            }
            insertDeny(db, adminGrant, "ctsv.users.manage", admin.userId());
            ctx.mvc().perform(get(PEOPLE).param("grantRoleCode", "cv_ctsv").param("grantModuleCode", "HOC_BONG")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].userId").value(Long.toString(second.userId())))
                    .andExpect(jsonPath("$.items[0].email").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].accountIds").doesNotHaveJsonPath());
            for (String query : List.of("grantRoleCode=sinh_vien", "grantRoleCode=admin_ctsv&grantModuleCode=DRL",
                    "grantModuleCode=UNKNOWN", "hasActiveGrant=1",
                    "roleCode=cv_ctsv&moduleCode=DRL&hasActiveGrant=false")) {
                ctx.mvc().perform(get(PEOPLE + "?" + query).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
            }
            ctx.setActor(second);
            ctx.mvc().perform(get(PEOPLE).param("grantRoleCode", "x").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void grantProfileFilterIncludesDualProfilesAndFiltersBeforeCountingAndPaging() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "selector-admin", true, false, true);
            insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            var staff = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-staff", true, true, true);
            var student = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-student", true, false, true);
            var dual = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-dual", true, true, true);
            var missing = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-missing", true, false, true);
            db.update("""
                    INSERT dbo.sinh_vien(mssv, ho_ten, nguoi_dung_id, thoi_diem_xoa)
                    VALUES ('P-STUDENT',N'Sinh viên',?,NULL),('P-DUAL',N'Kiêm nhiệm',?,NULL),
                           ('P-DELETED',N'Đã xóa',?,SYSUTCDATETIME())
                    """, student.userId(), dual.userId(), missing.userId());
            long staffGrant = insertCanonicalGrant(db, staff.userId(), "admin_ctsv", "CTSV");
            long studentGrant = insertCanonicalGrant(db, student.userId(), "admin_ctsv", "CTSV");
            long dualGrant = insertCanonicalGrant(db, dual.userId(), "admin_ctsv", "CTSV");
            long missingGrant = insertCanonicalGrant(db, missing.userId(), "admin_ctsv", "CTSV");
            String path = BASE + "/cap-quyen";
            var unfiltered = ctx.mvc().perform(get(path).param("roleCode", "admin_ctsv").param("moduleCode", "CTSV")
                            .param("keyword", "profile-")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(4))
                    .andExpect(jsonPath("$.items[0].grantId").value(Long.toString(missingGrant)))
                    .andReturn().getResponse();
            var originalEtag = mapper.readTree(unfiltered.getContentAsByteArray()).at("/items/1/etag").asText();
            ctx.mvc().perform(get(path).param("roleCode", "admin_ctsv").param("moduleCode", "CTSV")
                            .param("keyword", "profile-")
                            .param("profileType", "staff").param("page", "1").param("size", "1")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.page.totalPages").value(2))
                    .andExpect(jsonPath("$.items[0].grantId").value(Long.toString(staffGrant)));
            ctx.mvc().perform(get(path).param("roleCode", "admin_ctsv").param("moduleCode", "CTSV")
                            .param("keyword", "profile-")
                            .param("profileType", "student").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.items[0].grantId").value(Long.toString(dualGrant)))
                    .andExpect(jsonPath("$.items[0].etag").value(originalEtag))
                    .andExpect(jsonPath("$.items[1].grantId").value(Long.toString(studentGrant)));
            ctx.mvc().perform(get(path).param("userId", Long.toString(dual.userId())).param("profileType", "staff")
                            .param("keyword", "profile-dual").param("status", "ACTIVE")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].grantId").value(Long.toString(dualGrant)));
        });
    }

    @Test
    void grantProfileFilterRetainsStrictValidationAndExistingVisibilityAndPermissionGuards() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-validator", true, true, true);
            long grant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            String path = BASE + "/cap-quyen";
            for (String value : List.of("system", "STAFF", "staff,student", "staff' OR 1=1--")) {
                ctx.mvc().perform(get(path).param("profileType", value).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.errors[0].field").value("profileType"));
            }
            for (String second : List.of("staff", "student", "")) {
                ctx.mvc().perform(get(path).param("profileType", "staff", second).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.errors[0].field").value("profileType"));
            }
            insertDeny(db, grant, "ctsv.users.manage", admin.userId());
            ctx.mvc().perform(get(path).param("profileType", "staff").param("userId", Long.toString(admin.userId()))
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].email").doesNotHaveJsonPath());
            ctx.mvc().perform(get(path + "/" + grant).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            var member = createVerifiedUser(db, loginRole, ctx.issuer(), "profile-member", true, true, true);
            ctx.setActor(member);
            for (String value : List.of("staff", "INVALID")) {
                ctx.mvc().perform(get(path).param("profileType", value).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isForbidden());
            }
        });
    }

    @Test
    void effectivePermissionsIncludeGrantCountsAndOnlyVisibleLoginLinks() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var admin = createVerifiedUser(db, loginRole, ctx.issuer(), "count-admin", true, false, true);
            long adminGrant = insertCanonicalGrant(db, admin.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(admin);
            var staff = createVerifiedUser(db, loginRole, ctx.issuer(), "count-staff", true, true, true);
            var root = createVerifiedUser(db, loginRole, ctx.issuer(), "count-root", false, false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",
                    root.accountId().toString());
            insertCanonicalGrant(db, staff.userId(), "cv_ctsv", "DRL");
            insertCanonicalGrant(db, staff.userId(), "pho_truong_phong", "HOC_BONG");
            insertCanonicalGrant(db, staff.userId(), "pho_hieu_truong", "DRL", dbUtcNow(db).minusSeconds(5));
            long future = insertCanonicalGrant(db, staff.userId(), "cv_ctsv", "HOC_BONG");
            db.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu = DATEADD(day,1,SYSUTCDATETIME()) WHERE id=?",
                    future);
            long cancelled = insertCanonicalGrant(db, staff.userId(), "cv_ctsv", "MGHP");
            db.update("""
                    DECLARE @cancelled datetimeoffset(7) = DATEADD(day,1,SYSUTCDATETIME());
                    UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu = @cancelled, hieu_luc_den = @cancelled WHERE id=?
                    """, cancelled);
            String path = PEOPLE + "/" + staff.userId() + "/hieu-luc";
            ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.grantCounts.ACTIVE").value(2))
                    .andExpect(jsonPath("$.grantCounts.SCHEDULED").value(1))
                    .andExpect(jsonPath("$.grantCounts.ENDED").value(2))
                    .andExpect(jsonPath("$.accountIds[0]").value(staff.accountId().toString()));
            ctx.mvc().perform(get(PEOPLE + "/" + root.userId() + "/hieu-luc").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.grantCounts.ACTIVE").value(0))
                    .andExpect(jsonPath("$.grantCounts.SCHEDULED").value(0))
                    .andExpect(jsonPath("$.grantCounts.ENDED").value(0))
                    .andExpect(jsonPath("$.accountIds").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            insertDeny(db, adminGrant, "ctsv.users.manage", admin.userId());
            ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.grantCounts.ACTIVE").value(2))
                    .andExpect(jsonPath("$.accountIds").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
        });
    }
}
