package pbl6.ctsv.foundation.authz.admin;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.BASE;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.bindVerifiedLogin;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createAuthAccount;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.createVerifiedUser;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.dbUtcNow;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureSource;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.fixtureStaff;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertCanonicalGrant;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertDeny;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertUnboundStudent;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.insertVerifiedProfileLink;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.isoProblemMapper;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.count;
import static pbl6.ctsv.foundation.authz.admin.AuthzAdminItSupport.withSavepointRollback;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserAdminIT {
    static final String USERS = "/api/ctsv/nen-tang/quan-tri/nguoi-dung";
    static final String AUTH = "Bearer valid-token";
    final ObjectMapper mapper = isoProblemMapper();
    DataSource source;
    long role;

    @BeforeAll
    void prepare() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        role = new JdbcTemplate(source).queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'",
                Long.class);
    }

    @ParameterizedTest(name = "{0} unlinked source profiles")
    @ValueSource(ints = {0, 30_000})
    void schoolDirectoryKeepsCountsAndLastPageAcrossThousandsOfLinkedAccounts(int unlinkedProfiles) throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "scale-admin", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            // Bulk fixture only. No account creation/password hashing is timed. The outer transaction rolls back.
            db.update("""
                    SET NOCOUNT ON;
                    DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                    DECLARE @sample TABLE (loginId uniqueidentifier, code nvarchar(20) PRIMARY KEY);
                    INSERT @sample SELECT NEWID(), CONCAT('9', RIGHT('00000000'+CAST(value AS varchar(8)),8))
                    FROM GENERATE_SERIES(1,7501);
                    INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,TrangThai,PhienBanToken,
                                         ThoiDiemTao,ThoiDiemCapNhat)
                    SELECT loginId,code,code,?,1,1,@now,@now FROM @sample;
                    INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT loginId,? FROM @sample;
                    INSERT dbo.nguoi_dung(ho_ten,dang_hoat_dong,thoi_diem_tao,thoi_diem_cap_nhat,authz_version)
                    SELECT CONCAT(N'Synthetic ',code),1,@now,@now,0 FROM @sample;
                    INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,
                                                    thoi_diem_xac_minh,thoi_diem_tao)
                    SELECT u.id,?,LOWER(CONVERT(varchar(36),s.loginId)),@now,@now
                    FROM @sample s JOIN dbo.nguoi_dung u ON u.ho_ten=CONCAT(N'Synthetic ',s.code);
                    INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,mssv,ho_ten,nguoi_dung_id,
                                         trang_thai_hoc_tap_nguon)
                    SELECT ?,s.code,s.code,u.ho_ten,u.id,'DANG_HOC'
                    FROM @sample s JOIN dbo.nguoi_dung u ON u.ho_ten=CONCAT(N'Synthetic ',s.code);
                    INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,ActorID,TaiKhoanDichID,HanhDong,LyDo)
                    SELECT NEWID(),NEWID(),@now,?,loginId,N'ACCOUNT_LINKS_CHANGED',N'Synthetic scale test' FROM @sample;
                    INSERT dbo.LienKetHoSo(TaiKhoanID,HeThongNguon,LoaiHoSo,DinhDanhNguon,TaoLuc,XacMinhLuc,
                                           CanCuXacMinh,NhatKyTaoID)
                    SELECT s.loginId,'DAOTAO','student',s.code,@now,@now,N'Synthetic test',a.ID
                    FROM @sample s JOIN dbo.NhatKyAuth a ON a.TaiKhoanDichID=s.loginId;
                    """, AuthzAdminItSupport.SYNTHETIC_PHC_HASH, role, ctx.issuer(), fixtureSource(db),
                    actor.accountId().toString());
            if (unlinkedProfiles > 0) {
                db.update("""
                        INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,mssv,ho_ten,
                                             nguoi_dung_id,dang_hien_dien_nguon,trang_thai_hoc_tap_nguon)
                        SELECT ?,CONCAT('directory-unlinked-',value),CONCAT('unlinked-scale-',value),
                               N'Synthetic unlinked profile',NULL,1,'DANG_HOC'
                        FROM GENERATE_SERIES(1,?)
                        """, fixtureSource(db), unlinkedProfiles);
            }
            int samples = Math.max(20, Integer.getInteger("authz.directory.samples", 20));
            for (String view : List.of("accounts", "student", "unlinked")) {
                boolean unclaimedPage = "unlinked".equals(view);
                String tab = unclaimedPage ? "student" : view;
                var elapsedMs = new double[samples];
                for (int i = -3; i < samples; i++) {
                    var request = get(USERS).param("tab", tab).param("page", unclaimedPage ? "0" : "375").param("size", "20")
                            .header(HttpHeaders.AUTHORIZATION, AUTH);
                    if ("accounts".equals(tab)) {
                        request.param("profileType", "student");
                    }
                    if (unlinkedProfiles > 0 || unclaimedPage) {
                        // Exercise the selected status while retaining counters for the complete population.
                        request.param("status", unclaimedPage ? "NO_ACCOUNT" : "ACTIVE");
                    }
                    long start = System.nanoTime();
                    var response = ctx.mvc().perform(request);
                    double elapsed = (System.nanoTime() - start) / 1_000_000.0;
                    response.andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(7501))
                            .andExpect(jsonPath("$.page.hasNext").value(unclaimedPage && unlinkedProfiles > 20))
                            .andExpect(jsonPath("$.items.length()").value(unclaimedPage ? Math.min(unlinkedProfiles, 20) : 1));
                    if (unclaimedPage) {
                        response.andExpect(jsonPath("$.items[*].status", Matchers.everyItem(Matchers.is("NO_ACCOUNT"))))
                                .andExpect(jsonPath("$.counts.INCOMPLETE").value(0));
                    } else {
                        response.andExpect(jsonPath("$.items[0].username").value("900007501"));
                    }
                    if (unlinkedProfiles > 0 || unclaimedPage) {
                        response.andExpect(jsonPath("$.counts.NO_ACCOUNT")
                                .value("student".equals(tab) ? unlinkedProfiles : 0));
                    }
                    if (i >= 0) {
                        elapsedMs[i] = elapsed;
                    }
                }
                Arrays.sort(elapsedMs);
                double median = (elapsedMs[(samples - 1) / 2] + elapsedMs[samples / 2]) / 2;
                double p95 = elapsedMs[(int) Math.ceil(samples * 0.95) - 1];
                System.out.printf("AUTHZ directory %s linked=7501 unlinked=%d samples=%d medianMs=%.2f p95Ms=%.2f%n",
                        view, unlinkedProfiles, samples, median, p95);
                assertThat(median).as("%s directory median with %d unlinked profiles", view, unlinkedProfiles)
                        .isLessThanOrEqualTo(300.0);
                assertThat(p95).as("%s directory p95 with %d unlinked profiles", view, unlinkedProfiles)
                        .isLessThanOrEqualTo(800.0);
            }
        });
    }

    @Test
    void provisionFiltersUseUsersPermissionAndCurrentSourceOnly() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "lookup-admin", true, false, true);
            var grant = insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            long sis = fixtureSource(db);
            db.update("""
                    INSERT dbo.lop_sinh_hoat(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon)
                    VALUES ('A10',N'Lớp 10',?,'a10',1),('A12',N'Lớp 12',?,'a12',1),
                           ('A08',N'Lớp cũ',?,'a08',0),('A09',N'Lớp ngoài nguồn',NULL,NULL,1)
                    """, sis, sis, sis);
            var path = USERS + "/bo-loc";
            var first = ctx.mvc().perform(get(path).param("kind", "classes").param("keyword", "lớp")
                    .param("size", "1").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("A10"))
                    .andExpect(jsonPath("$.page.hasNext").value(true)).andReturn().getResponse();
            var id = mapper.readTree(first.getContentAsByteArray()).at("/items/0/id").asText();
            ctx.mvc().perform(get(path).param("kind", "classes").param("id", id).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].name").value("Lớp 10"))
                    .andExpect(jsonPath("$.page.hasNext").value(false));
            ctx.mvc().perform(get(path).param("kind", "classes").param("keyword", "A").param("page", "1")
                    .param("size", "1").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].code").value("A12")).andExpect(jsonPath("$.page.hasNext").value(false));
            ctx.mvc().perform(get(path).param("kind", "classes").param("keyword", "%")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(path).param("kind", "classes").param("id", "999999999999")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            for (var kind : List.of("units", "cohorts")) {
                ctx.mvc().perform(get(path).param("kind", kind).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk());
            }
            for (var invalid : List.of("kind=semesters", "kind=classes&id=1&page=0", "kind=units&size=101",
                    "kind=classes&kind=units", "kind=units&unused=1", "id=3")) {
                ctx.mvc().perform(get(path + "?" + invalid).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isBadRequest());
            }
            insertDeny(db, grant, "ctsv.users.manage", actor.userId());
            ctx.mvc().perform(get(path).param("kind", "classes").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void accountsArePagedByLoginAndNeverExposeRootDetails() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "directory-admin", true, false, true);
            long grant = insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var owner = createVerifiedUser(db, role, ctx.issuer(), "directory-a", true, false, true);
            var other = createAuthAccount(db, role, "u.directory-b", false, true);
            bindVerifiedLogin(db, owner.userId(), ctx.issuer(), other);
            var root = createVerifiedUser(db, role, ctx.issuer(), "directory-c", true, false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",
                    root.accountId().toString());
            long rootStaff = fixtureStaff(db, fixtureSource(db), "root-hidden-code", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", root.userId(), rootStaff);
            insertVerifiedProfileLink(db, actor.accountId(), root.accountId(), "DAOTAO", "staff", "ext-root-hidden-code");
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "Nguoi dung directory-a")
                    .param("size", "1").param("page", "1").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(2))
                    .andExpect(jsonPath("$.counts.LOCKED").value(1)).andExpect(jsonPath("$.page.hasNext").value(true))
                    .andExpect(jsonPath("$.items[0].username").value("u.directory-admin"));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.directory-")
                    .param("status", "LOCKED").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(3))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].accountId").value(other.toString()));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.directory-c")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].rootAdmin").value(true))
                    .andExpect(jsonPath("$.items[0].allowedActions").isEmpty())
                    .andExpect(jsonPath("$.items[0].fullName").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].profileTypes").doesNotHaveJsonPath());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "Nguoi dung directory-c")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "root-hidden-code")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.counts.ACTIVE").value(0)).andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.directory-c")
                    .param("profileType", "staff").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.counts.ACTIVE").value(0)).andExpect(jsonPath("$.items").isEmpty());
            for (var field : List.of("classId", "profileType", "status")) {
                ctx.mvc().perform(get(USERS).param("tab", "accounts").param(field, "NO_ACCOUNT")
                        .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isBadRequest());
            }
            insertDeny(db, grant, "ctsv.users.manage", actor.userId());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void directoryKeepsRootMaskingIndependentOfActivePortalAccessAndRoleCount() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "flags-manager", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var root = createVerifiedUser(db, role, ctx.issuer(), "flags-root", true, false, true);
            var plain = createVerifiedUser(db, role, ctx.issuer(), "flags-plain", true, false, false);
            db.update("""
                    INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN';
                    UPDATE dbo.VaiTro SET TrangThai=0 WHERE MaVaiTro=N'AUTH_ADMIN';
                    INSERT dbo.VaiTro(MaVaiTro,TrangThai) VALUES (N'flags_disabled',0);
                    INSERT dbo.VaiTro_ChucNang SELECT r.ID,f.ID FROM dbo.VaiTro r CROSS JOIN dbo.ChucNang f
                    WHERE r.MaVaiTro=N'flags_disabled' AND f.MaChucNang=N'ctsv.access';
                    INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'flags_disabled';
                    """, root.accountId().toString(), plain.accountId().toString());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.flags-")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.counts.ACTIVE").value(2))
                    .andExpect(jsonPath("$.counts.INCOMPLETE").value(1))
                    .andExpect(jsonPath("$.items[*].username", Matchers.contains("u.flags-manager", "u.flags-plain", "u.flags-root")))
                    .andExpect(jsonPath("$.items[1].status").value("INCOMPLETE"))
                    .andExpect(jsonPath("$.items[1].rootAdmin").value(false))
                    .andExpect(jsonPath("$.items[2].status").value("ACTIVE"))
                    .andExpect(jsonPath("$.items[2].rootAdmin").value(true))
                    .andExpect(jsonPath("$.items[2].allowedActions").isEmpty())
                    .andExpect(jsonPath("$.items[2].fullName").doesNotHaveJsonPath());
        });
    }

    @Test
    void accountProfileCandidatesMatchSourceAndTypeBeforeCountingAndPaging() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "candidate-manager", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            long sis = fixtureSource(db);
            long otherSource = db.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong) VALUES ('CANDIDATE-OTHER',N'Other fixture source',1);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint)
                    """, Long.class);

            var locked = createVerifiedUser(db, role, ctx.issuer(), "candidate-c", false, false, true);
            long lockedStaff = fixtureStaff(db, sis, "candidate-locked", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", locked.userId(), lockedStaff);
            insertVerifiedProfileLink(db, actor.accountId(), locked.accountId(), "DAOTAO", "staff", "ext-candidate-locked");

            var pending = createAuthAccount(db, role, "u.candidate-b", true, true);
            fixtureStaff(db, sis, "candidate-pending", "0", null, null);
            long otherStaff = fixtureStaff(db, otherSource, "candidate-other-source", "0", null, null);
            db.update("UPDATE dbo.can_bo SET ma_dinh_danh_ben_ngoai=? WHERE id=?", "ext-candidate-pending", otherStaff);
            insertVerifiedProfileLink(db, actor.accountId(), pending, "DAOTAO", "staff", "ext-candidate-pending");

            var active = createVerifiedUser(db, role, ctx.issuer(), "candidate-a", true, false, true);
            long activeStaff = fixtureStaff(db, sis, "candidate-active", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", active.userId(), activeStaff);
            insertVerifiedProfileLink(db, actor.accountId(), active.accountId(), "DAOTAO", "staff", "ext-candidate-active");

            var student = createAuthAccount(db, role, "u.candidate-d", true, true);
            insertUnboundStudent(db, sis, "ext-candidate-pending", "000099999", "Student with the same source key");
            insertVerifiedProfileLink(db, actor.accountId(), student, "DAOTAO", "student", "ext-candidate-pending");
            var differentCase = createAuthAccount(db, role, "u.candidate-e", true, true);
            insertVerifiedProfileLink(db, actor.accountId(), differentCase, "DAOTAO", "staff", "EXT-CANDIDATE-PENDING");
            var ownerOnly = createVerifiedUser(db, role, ctx.issuer(), "candidate-f", true, false, true);
            long ownerOnlyStaff = fixtureStaff(db, sis, "candidate-owner-only", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", ownerOnly.userId(), ownerOnlyStaff);

            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-")
                    .param("profileType", "staff").param("size", "2").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(1))
                    .andExpect(jsonPath("$.counts.INCOMPLETE").value(1)).andExpect(jsonPath("$.counts.LOCKED").value(1))
                    .andExpect(jsonPath("$.page.hasNext").value(true))
                    .andExpect(jsonPath("$.items[*].username", Matchers.contains("u.candidate-a", "u.candidate-b")))
                    .andExpect(jsonPath("$.items[1].profileTypes", Matchers.contains("staff")))
                    .andExpect(jsonPath("$.items[1].allowedActions", Matchers.hasItem("completeAccount")));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-")
                    .param("profileType", "staff").param("size", "2").param("page", "1")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.hasNext").value(false))
                    .andExpect(jsonPath("$.items[*].username", Matchers.contains("u.candidate-c")));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-")
                    .param("profileType", "staff").param("status", "LOCKED").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(1))
                    .andExpect(jsonPath("$.counts.INCOMPLETE").value(1)).andExpect(jsonPath("$.counts.LOCKED").value(1))
                    .andExpect(jsonPath("$.items[*].username", Matchers.contains("u.candidate-c")));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-")
                    .param("profileType", "student").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].username", Matchers.contains("u.candidate-d")));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "candidate-other-source")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-e")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].issues", Matchers.contains("LINK_CONFLICT")))
                    .andExpect(jsonPath("$.items[0].allowedActions", Matchers.not(Matchers.hasItem("completeAccount"))));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "u.candidate-f")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].status").value("INCOMPLETE"))
                    .andExpect(jsonPath("$.items[0].issues", Matchers.contains("LINK_CONFLICT")));
        });
    }

    @Test
    void conflictingLoginCannotRevealAnotherIdentitiesProfile() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "conflict-admin", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var root = createVerifiedUser(db, role, ctx.issuer(), "protected-l1", true, false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",
                    root.accountId().toString());
            long staff = fixtureStaff(db, fixtureSource(db), "hidden999", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", root.userId(), staff);
            var ordinary = createAuthAccount(db, role, "unbound-login", true, true);
            insertVerifiedProfileLink(db, actor.accountId(), ordinary, "DAOTAO", "staff",
                    "ext-hidden999");
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "hidden999")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "unbound-login")
                    .header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].fullName").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].issues", Matchers.hasItem("LINK_CONFLICT")));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", "unbound-login")
                    .param("profileType", "staff").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.counts.INCOMPLETE").value(0)).andExpect(jsonPath("$.items").isEmpty());
            ctx.mvc().perform(get(USERS + "/tai-khoan/" + ordinary).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.profiles").isEmpty())
                    .andExpect(jsonPath("$.allowedActions", Matchers.not(Matchers.hasItem("completeAccount"))));
        });
    }

    @Test
    void permissionsAreIndependentOnAllSixLegacyPathsAndGrantReads() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "scope", true, false, true);
            long grant = insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            var target = createVerifiedUser(db, role, ctx.issuer(), "private", true, true, true);
            long targetGrant = insertCanonicalGrant(db, target.userId(), "cv_ctsv", "DRL");
            ctx.setActor(actor);
            String person = BASE + "/nguoi-dung/" + target.userId();
            ctx.mvc().perform(get(person).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value("private@dut.udn.vn"));
            insertDeny(db, grant, "ctsv.users.manage", actor.userId());
            ctx.mvc()
                    .perform(get(BASE + "/nguoi-dung").param("keyword", "Nguoi dung private")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].userId").value(Long.toString(target.userId())))
                    .andExpect(jsonPath("$.items[0].staffId").value(Long.toString(target.staffId())))
                    .andExpect(jsonPath("$.items[0].email").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].accountIds").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].etag").doesNotHaveJsonPath());
            for (String query : List.of("private@", "CB-private")) {
                for (String path : List.of("/nguoi-dung", "/cap-quyen")) {
                    ctx.mvc().perform(get(BASE + path).param("keyword", query).header(HttpHeaders.AUTHORIZATION, AUTH))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
                }
            }
            for (var request : List.of(get(person), get(BASE + "/tai-khoan-chua-kich-hoat"),
                    get(BASE + "/ho-so-chua-gan"), post(BASE + "/nguoi-dung"), patch(person))) {
                ctx.mvc().perform(request.header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isForbidden());
            }
            for (String path : List.of(person + "/hieu-luc", BASE + "/cap-quyen/" + targetGrant)) {
                ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            }
            ctx.mvc()
                    .perform(get(BASE + "/cap-quyen").param("userId", Long.toString(target.userId()))
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].email").doesNotHaveJsonPath());
            db.update("DELETE dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id=?", grant);
            ctx.mvc().perform(get(person).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value("private@dut.udn.vn"));
        });
    }

    @Test
    void lockedRootAndSharedIdentityAreProtectedEvenOnLegacyRoutes() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "guardian", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var linked = createVerifiedUser(db, role, ctx.issuer(), "shared", true, false, true);
            String path = BASE + "/nguoi-dung/" + linked.userId();
            var tag = ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            var root = createAuthAccount(db, role, "protected", false, true);
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",
                    root.toString());
            for (var query : List.of("protected", root.toString())) {
                ctx.mvc()
                        .perform(get(BASE + "/tai-khoan-chua-kich-hoat").param("keyword", query)
                                .header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            }
            ctx.mvc()
                    .perform(post(BASE + "/nguoi-dung").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"accountId":"%s","fullName":"Protected","profiles":[],"reason":"Test root policy"}
                                    """.formatted(root)))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
            bindVerifiedLogin(db, linked.userId(), ctx.issuer(), root);
            var sourceId = fixtureSource(db);
            long staff = fixtureStaff(db, sourceId, "share", "0", null, null);
            db.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", linked.userId(), staff);
            insertVerifiedProfileLink(db, actor.accountId(), root, "DAOTAO", "staff", "ext-share");
            ctx.mvc().perform(get(USERS + "/tai-khoan/" + linked.accountId()).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.profiles").isEmpty())
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            fixtureStaff(db, sourceId, "other", "0", null, null);
            insertVerifiedProfileLink(db, actor.accountId(), linked.accountId(), "DAOTAO", "staff",
                    "ext-other");
            ctx.mvc()
                    .perform(get(USERS).param("tab", "staff").param("keyword", "other")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].userId").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.items[0].accountOptions.length()").value(2)).andExpect(
                            jsonPath("$.items[0].allowedActions", Matchers.contains("lockAccount", "resetPassword")));
            ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isForbidden());
            ctx.mvc()
                    .perform(patch(path).header(HttpHeaders.AUTHORIZATION, AUTH).header(HttpHeaders.IF_MATCH, tag)
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"fullName":"Changed","reason":"Test shared identity"}
                                    """))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        });
    }

    @Test
    void systemAccountLifecycleChecksEtagsUsesOneTransactionAndNeverGrantsBusinessRoles() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "system-manager", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            String key = UUID.randomUUID().toString();
            String payload = """
                    {"tab":"system","username":" 000abc ","fullName":"Synthetic account","initialPassword":"1","reason":"Tao tai khoan thu"}
                    """;
            String accounts = USERS + "/tai-khoan";
            var response = ctx.mvc()
                    .perform(post(accounts).header(HttpHeaders.AUTHORIZATION, AUTH).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isCreated()).andExpect(header().exists(HttpHeaders.LOCATION))
                    .andExpect(header().exists(HttpHeaders.ETAG)).andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.username").value("000abc")).andExpect(jsonPath("$.ctsvAccess").value(true))
                    .andExpect(jsonPath("$.initialPassword").doesNotHaveJsonPath()).andReturn().getResponse();
            var data = mapper.readTree(response.getContentAsByteArray());
            String id = data.path("accountId").asText();
            String path = accounts + "/" + id;
            var tag = response.getHeader(HttpHeaders.ETAG);
            assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo(path);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",
                    Integer.class, data.get("userId").asLong())).isZero();
            assertThat(db.queryForList(
                    """
                            SELECT r.MaVaiTro FROM dbo.TaiKhoan_VaiTro t JOIN dbo.VaiTro r ON t.VaiTroID=r.ID WHERE t.TaiKhoanID=?
                            """,
                    String.class, id)).containsExactly("CTSV_USER");
            String hash = db.queryForObject("SELECT MatKhauHash FROM dbo.TaiKhoan WHERE ID=?", String.class, id);
            ctx.mvc()
                    .perform(post(accounts).header(HttpHeaders.AUTHORIZATION, AUTH).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(payload.replace("\"1\"", "\"different\"")))
                    .andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed", "true"))
                    .andExpect(jsonPath("$.accountId").value(id));
            assertThat(
                    hash.equals(db.queryForObject("SELECT MatKhauHash FROM dbo.TaiKhoan WHERE ID=?", String.class, id)))
                    .isTrue();
            ctx.mvc()
                    .perform(get(USERS).param("tab", "system").param("keyword", "000").header(HttpHeaders.AUTHORIZATION,
                            AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.ACTIVE").value(1))
                    .andExpect(jsonPath("$.items[0].accountId").value(id));
            ctx.mvc().perform(
                    get(USERS).param("tab", "system").param("classId", "3").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isBadRequest());
            String lock = "{\"active\":false,\"reason\":\"Khoa tai khoan thu\"}";
            ctx.mvc()
                    .perform(put(path + "/trang-thai").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .contentType(MediaType.APPLICATION_JSON).content(lock))
                    .andExpect(status().isPreconditionRequired());
            String lockTag = ctx.mvc()
                    .perform(put(path + "/trang-thai").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON).content(lock))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCKED"))
                    .andExpect(jsonPath("$.identityActive").value(true)).andReturn().getResponse()
                    .getHeader(HttpHeaders.ETAG);
            String reset = "{\"newPassword\":\"12345\",\"reason\":\"Cap lai mat khau\"}";
            ctx.mvc()
                    .perform(put(path + "/mat-khau").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON).content(reset))
                    .andExpect(status().isPreconditionFailed());
            String activeTag = ctx.mvc()
                    .perform(put(path + "/trang-thai").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, lockTag).contentType(MediaType.APPLICATION_JSON)
                            .content(lock.replace("false", "true")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE")).andReturn()
                    .getResponse().getHeader(HttpHeaders.ETAG);
            ctx.mvc().perform(put(path + "/mat-khau").header(HttpHeaders.AUTHORIZATION, AUTH)
                    .header(HttpHeaders.IF_MATCH, activeTag).contentType(MediaType.APPLICATION_JSON).content(reset))
                    .andExpect(status().isNoContent());
            assertThat(
                    hash.equals(db.queryForObject("SELECT MatKhauHash FROM dbo.TaiKhoan WHERE ID=?", String.class, id)))
                    .isFalse();
            ctx.mvc().perform(put(path + "/mat-khau").header(HttpHeaders.AUTHORIZATION, AUTH)
                    .header(HttpHeaders.IF_MATCH, activeTag).contentType(MediaType.APPLICATION_JSON).content(reset))
                    .andExpect(status().isPreconditionFailed());
        });
    }

    @Test
    void completeOneExistingAccountDoesNotReplaceItsPassword() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "complete-actor", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var target = createAuthAccount(db, role, "missing-access", true, false);
            String path = USERS + "/tai-khoan/" + target;
            String tag = ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("INCOMPLETE")).andReturn().getResponse()
                    .getHeader(HttpHeaders.ETAG);
            var before = db.queryForObject("SELECT MatKhauHash FROM dbo.TaiKhoan WHERE ID=?", String.class,
                    target.toString());
            ctx.mvc()
                    .perform(post(path + "/hoan-tat").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON).content("""
                                    {"fullName":"Synthetic existing","profiles":[],"reason":"Hoan tat tai khoan thu"}
                                    """))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.linkedAccountCount").value(1));
            assertThat(before.equals(db.queryForObject("SELECT MatKhauHash FROM dbo.TaiKhoan WHERE ID=?", String.class,
                    target.toString()))).isTrue();
        });
    }

    @Test
    void sourceDirectoryAndSingleCreationRespectRealKeysAndMissingStatus() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "source-actor", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            long sourceId = fixtureSource(db);
            assertThat(db.queryForObject("SELECT @@OPTIONS & 512", Integer.class)).as("SQL Server NOCOUNT").isZero();
            long staff = fixtureStaff(db, sourceId, "00123", " 0 ", null, null);
            fixtureStaff(db, sourceId, "00234", null, null, null);
            fixtureStaff(db, sourceId, "00345", "0", "990", null);
            fixtureStaff(db, sourceId, "00456", "0", "123", "1");
            long unit = db.queryForObject(
                    """
                            SET NOCOUNT ON;
                            INSERT dbo.don_vi(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) VALUES ('NO-NAME',NULL,?,'unit-src');
                            SELECT CAST(SCOPE_IDENTITY() AS bigint)
                            """,
                    Long.class, sourceId);
            db.update("UPDATE dbo.can_bo SET dia_chi_email='staff@example.org',don_vi_nguon_id=? WHERE id=?", unit,
                    staff);
            ctx.mvc()
                    .perform(get(USERS).param("tab", "staff").param("employmentStatus", "WORKING")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.NO_ACCOUNT").value(1))
                    .andExpect(jsonPath("$.items[0].profileId").value(Long.toString(staff)))
                    .andExpect(jsonPath("$.items[0].eligibleForBatch").value(true))
                    .andExpect(jsonPath("$.items[0].suggestedEmail").value("staff@example.org"))
                    .andExpect(jsonPath("$.items[0].unitName").value(Matchers.nullValue()));
            for (String state : List.of("UNKNOWN", "EXCLUDED")) {
                ctx.mvc()
                        .perform(get(USERS).param("tab", "staff").param("employmentStatus", state)
                                .header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.counts.NO_ACCOUNT").value(state.equals("UNKNOWN") ? 1 : 2))
                        .andExpect(jsonPath("$.items[0].eligibleForBatch").value(false));
            }
            String payload = """
                    {"tab":"staff","profileId":"%d","initialPassword":"00123","reason":"Cap tai khoan theo ho so"}
                    """.formatted(staff);
            var account = ctx.mvc()
                    .perform(post(USERS + "/tai-khoan").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("00123"))
                    .andExpect(jsonPath("$.profiles[0].authVerified").value(true))
                    .andExpect(jsonPath("$.profiles[0].identityLinked").value(true))
                    .andExpect(jsonPath("$.email").doesNotExist()).andReturn().getResponse();
            assertThat(db.queryForObject("SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=?", Long.class, staff))
                    .isEqualTo(mapper.readTree(account.getContentAsByteArray()).get("userId").asLong());
            ctx.mvc()
                    .perform(post(USERS + "/tai-khoan").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isConflict());
        });
    }

    @Test
    void selfChangeDoesNotRequireFoundationOrCtsvAccessAndRevokesAllSessions() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var auth = ctx.auth();
            String name = "bootstrap." + UUID.randomUUID();
            if (!auth.bootstrap(name, "x")) {
                // Bootstrap is intentionally one-time; use our own Auth-only account on repeat runs.
                auth.installLegacySecret(createAuthAccount(ctx.jdbc(), role, name, true, false), "x");
            }
            assertThat(ctx.jdbc().queryForObject("SELECT @@OPTIONS & 512", Integer.class)).as("NOCOUNT after bootstrap")
                    .isZero();
            var actor = auth.login(name, "x");
            var second = auth.login(name, "x");
            assertThatThrownBy(() -> auth.changePassword(actor, "wrong", "valid")).isInstanceOf(AuthFailure.class)
                    .hasMessage("CURRENT_PASSWORD_INVALID");
            assertThatThrownBy(() -> auth.changePassword(actor, "x", " ".repeat(12))).isInstanceOf(AuthFailure.class)
                    .hasMessage("PASSWORD_INVALID");
            auth.changePassword(actor, "x", " 1 ");
            assertThatThrownBy(() -> auth.changePassword(second, " 1 ", "x")).isInstanceOf(AuthFailure.class)
                    .hasMessage("TOKEN_REVOKED");
            assertThat(ctx.jdbc().queryForObject("""
                    SELECT COUNT(*) FROM dbo.RefreshToken WHERE TaiKhoanID=? AND ThuHoiLuc IS NULL
                    """, Integer.class, actor.accountId().toString())).isZero();
            assertThatThrownBy(() -> auth.login(name, "1")).hasMessage("AUTHENTICATION_FAILED");
            assertThat(auth.login(name, " 1 ").tokenVersion()).isEqualTo(actor.tokenVersion() + 1);
            String legacy = " ".repeat(12);
            auth.installLegacySecret(actor.accountId(), legacy);
            var active = auth.login(name, legacy);
            auth.changePassword(active, legacy, "😀".repeat(1024));
            assertThat(auth.login(name, "😀".repeat(1024)).accountId()).isEqualTo(actor.accountId());
        });
    }

    @Test
    void accountProtectionAlsoAppliesToReplayDirectResetStatusAndSelfLock() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "manager", true, false, true);
            long grant = insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var path = USERS + "/tai-khoan";
            var lock = "{\"active\":false,\"reason\":\"Kiem tra bao ve\"}";
            var own = path + "/" + actor.accountId();
            var selfTag = ctx.mvc().perform(get(own).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.allowedActions", Matchers.not(Matchers.hasItem("lockAccount"))))
                    .andExpect(jsonPath("$.allowedActions", Matchers.not(Matchers.hasItem("lockIdentity")))).andReturn()
                    .getResponse().getHeader(HttpHeaders.ETAG);
            ctx.mvc()
                    .perform(put(own + "/trang-thai").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, selfTag).contentType(MediaType.APPLICATION_JSON)
                            .content(lock))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("SELF_LOCKOUT_FORBIDDEN"));
            String key = UUID.randomUUID().toString();
            String payload = """
                    {"tab":"system","username":"becomes-root","fullName":"Root candidate","initialPassword":"1","reason":"Cap tai khoan thu"}
                    """;
            var created = ctx.mvc()
                    .perform(post(path).header(HttpHeaders.AUTHORIZATION, AUTH).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isCreated()).andReturn().getResponse();
            String account = mapper.readTree(created.getContentAsByteArray()).get("accountId").asText();
            db.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'", account);
            db.update("UPDATE dbo.TaiKhoan SET TrangThai=0,PhienBanToken=PhienBanToken+1 WHERE ID=?", account);
            var root = path + "/" + account;
            ctx.mvc().perform(get(root).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.rootAdmin").value(true)).andExpect(jsonPath("$.status").value("LOCKED"))
                    .andExpect(jsonPath("$.allowedActions").isEmpty())
                    .andExpect(jsonPath("$.profiles").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.userId").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.email").doesNotHaveJsonPath());
            for (var request : List.of(post(path).header("Idempotency-Key", key).content(payload),
                    put(root + "/trang-thai").content(lock.replace("false", "true")),
                    put(root + "/mat-khau").content("{\"newPassword\":\"x\",\"reason\":\"Kiem tra bao ve\"}"),
                    post(root + "/hoan-tat").content("{\"profiles\":[],\"reason\":\"Kiem tra bao ve\"}"))) {
                ctx.mvc()
                        .perform(request.header(HttpHeaders.AUTHORIZATION, AUTH).contentType(MediaType.APPLICATION_JSON)
                                .header(HttpHeaders.IF_MATCH, created.getHeader(HttpHeaders.ETAG)))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
            }
            insertDeny(db, grant, "ctsv.users.manage", actor.userId());
            ctx.mvc().perform(get(USERS).param("tab", "system").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
            ctx.mvc()
                    .perform(post(path).header("Idempotency-Key", key).header(HttpHeaders.AUTHORIZATION, AUTH)
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void staleEntryCannotBorrowAnotherActiveIdentityAndMalformedIdsAreRejected() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "binding", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            ctx.mvc().perform(get(USERS + "/tai-khoan/1-1-1-1-1").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isBadRequest());
            var malformed = createVerifiedUser(db, role, ctx.issuer(), "malformed", true, false, true);
            db.update(
                    "UPDATE dbo.dinh_danh_dang_nhap SET ma_chu_the_dang_nhap=ma_chu_the_dang_nhap+' ' WHERE nguoi_dung_id=?",
                    malformed.userId());
            ctx.mvc().perform(get(BASE + "/nguoi-dung/" + malformed.userId()).header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("BUSINESS_STATE_CONFLICT"));
            var other = createAuthAccount(db, role, "other", true, true);
            ctx.setActor(actor.userId(), other, "other", null);
            ctx.mvc().perform(get(USERS).param("tab", "system").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void dualProfileCompletionRequiresAllVerifiedLinksAndNeverClaimsAnAbsentStudent() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "dual-manager", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var id = createAuthAccount(db, role, "dual-target", true, false);
            long sis = fixtureSource(db);
            long staff = fixtureStaff(db, sis, "cb777", "0", null, null);
            long student = insertUnboundStudent(db, sis, "sv-dual", "000012345",
                    "Synthetic student");
            db.update("UPDATE dbo.sinh_vien SET trang_thai_hoc_tap_nguon='OTHER' WHERE id=?", student);
            ctx.mvc()
                    .perform(get(USERS).param("tab", "student").param("studyStatus", "UNKNOWN")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("000012345"))
                    .andExpect(jsonPath("$.items[0].eligibleForBatch").value(false))
                    .andExpect(jsonPath("$.items[0].className").value(Matchers.nullValue()));
            insertVerifiedProfileLink(db, actor.accountId(), id, "DAOTAO", "staff", "ext-cb777");
            insertVerifiedProfileLink(db, actor.accountId(), id, "DAOTAO", "student", "sv-dual");
            ctx.mvc().perform(get(USERS).param("tab", "student").param("status", "NO_ACCOUNT")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.counts.INCOMPLETE").value(1))
                    .andExpect(jsonPath("$.counts.NO_ACCOUNT").value(0)).andExpect(jsonPath("$.items").isEmpty());
            for (String term : List.of("000012345", "cb777", "dual-target", "Synthetic student")) {
                ctx.mvc().perform(get(USERS).param("tab", "accounts").param("keyword", term)
                        .param("profileType", "staff").header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.counts.INCOMPLETE").value(1))
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.items[0].accountId").value(id.toString()))
                        .andExpect(jsonPath("$.items[0].profileTypes", Matchers.containsInAnyOrder("staff", "student")));
            }
            String path = USERS + "/tai-khoan/" + id;
            String one = "{\"profileType\":\"staff\",\"profileId\":\"" + staff + "\"}";
            String both = one + ",{\"profileType\":\"student\",\"profileId\":\"" + student + "\"}";
            String payload = "{\"profiles\":[%s],\"reason\":\"Complete both profiles\"}";
            db.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?", student);
            ctx.mvc()
                    .perform(get(USERS).param("tab", "staff").param("keyword", "cb777")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].accountId").value(id.toString()))
                    .andExpect(
                            jsonPath("$.items[0].allowedActions", Matchers.not(Matchers.hasItem("completeAccount"))));
            ctx.mvc()
                    .perform(get(USERS).param("tab", "student").param("keyword", "000012345")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(
                            jsonPath("$.items[0].allowedActions", Matchers.not(Matchers.hasItem("completeAccount"))));
            for (var selection : List.of(one, both)) {
                var tag = ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INCOMPLETE"))
                        .andExpect(jsonPath("$.allowedActions", Matchers.not(Matchers.hasItem("completeAccount"))))
                        .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
                ctx.mvc()
                        .perform(post(path + "/hoan-tat").header(HttpHeaders.AUTHORIZATION, AUTH)
                                .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                                .content(payload.formatted(selection)))
                        .andExpect(status().isConflict());
                assertThat(db.queryForObject("SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=?", Long.class, staff))
                        .isNull();
            }
            db.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=1 WHERE id=?", student);
            ctx.mvc()
                    .perform(get(USERS).param("tab", "staff").param("keyword", "cb777")
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].allowedActions", Matchers.hasItem("completeAccount")));
            var tag = ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            ctx.mvc()
                    .perform(post(path + "/hoan-tat").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                            .content(payload.formatted(both)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.profiles[0].identityLinked").value(true))
                    .andExpect(jsonPath("$.profiles[1].identityLinked").value(true));
        });
    }

    @Test
    void aFailureBetweenAuthAndIdentityRollsBackLinksRoleAccountAuditAndReceipt() throws Exception {
        withSavepointRollback(source, mapper, true, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "atomic", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var staff = fixtureStaff(db, fixtureSource(db), "00891", "0", null, null);
            var key = UUID.randomUUID();
            var inTx = new AtomicBoolean();
            Mockito.doAnswer(invocation -> {
                inTx.set(true);
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE MaTuongQuan=?", key.toString()))
                        .isPositive();
                assertThat(count(db, "SELECT COUNT(*) FROM dbo.LienKetHoSo WHERE DinhDanhNguon='ext-00891'")).isOne();
                throw AuthzException.unavailable();
            }).when(ctx.identityService()).insertIdentity(Mockito.any(), Mockito.anyString(), Mockito.isNull(),
                    Mockito.eq(staff), Mockito.isNull());
            ctx.mvc().perform(post(USERS + "/tai-khoan").header(HttpHeaders.AUTHORIZATION, AUTH)
                    .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content("""
                            {"tab":"staff","profileId":"%d","initialPassword":"0","reason":"Atomicity check"}
                            """.formatted(staff))).andExpect(status().isServiceUnavailable());
            assertThat(inTx.get()).isTrue();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE MaTuongQuan=?", key.toString())).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.LienKetHoSo WHERE DinhDanhNguon='ext-00891'")).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap='00891'")).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key=?",
                    key.toString())).isZero();
            assertThat(count(db, "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE actor_user_id=?", actor.userId()))
                    .isZero();
        });
    }

    @Test
    void finiteAdminCannotRemoveLastPermanentAdminAndAuditDoesNotExposeAccountAfterDeny() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "finite-admin", true, false, true);
            long grant = insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV", dbUtcNow(db).plusSeconds(3600));
            var last = createVerifiedUser(db, role, ctx.issuer(), "last-admin", true, false, true);
            insertCanonicalGrant(db, last.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            String path = USERS + "/tai-khoan/" + last.accountId();
            String tag = ctx.mvc().perform(get(path).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            ctx.mvc()
                    .perform(put(path + "/trang-thai").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false,\"reason\":\"Protect permanent administrator\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("LAST_ADMIN_PROTECTED"));
            ctx.mvc()
                    .perform(put(path + "/mat-khau").header(HttpHeaders.AUTHORIZATION, AUTH)
                            .header(HttpHeaders.IF_MATCH, tag).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"newPassword\":\"x\",\"reason\":\"Reset only this account\"}"))
                    .andExpect(status().isNoContent());
            insertDeny(db, grant, "ctsv.users.manage", actor.userId());
            ctx.mvc()
                    .perform(get(BASE + "/nhat-ky").param("targetId", last.accountId().toString())
                            .header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        });
    }

    @Test
    void closedSyncGateStopsLegacyPickerActivationAndAttachmentBeforeWriting() throws Exception {
        withSavepointRollback(source, mapper, true, ctx -> {
            var db = ctx.jdbc();
            var actor = createVerifiedUser(db, role, ctx.issuer(), "gate-actor", true, false, true);
            insertCanonicalGrant(db, actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var existing = createVerifiedUser(db, role, ctx.issuer(), "gate-existing", true, false, true);
            var fresh = createAuthAccount(db, role, "gate-fresh", true, true);
            var staff = fixtureStaff(db, fixtureSource(db), "sg009", "0", null, null);
            insertVerifiedProfileLink(db, actor.accountId(), fresh, "DAOTAO", "staff",
                    "ext-sg009");
            var target = BASE + "/nguoi-dung/" + existing.userId();
            var tag = ctx.mvc().perform(get(target).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                    .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            Mockito.doThrow(new AuthzException(503, "SYNC_IN_PROGRESS", "NONE", "Busy", "Sync in progress"))
                    .when(ctx.support()).source(Set.of("staff"));
            Mockito.doThrow(new AuthzException(503, "SYNC_IN_PROGRESS", "NONE", "Busy", "Sync in progress"))
                    .when(ctx.support()).source(Set.of("students", "staff"));
            ctx.mvc().perform(get(USERS).param("tab", "accounts").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isServiceUnavailable());
            ctx.mvc().perform(get(USERS).param("tab", "accounts").param("profileType", "system")
                    .param("keyword", "u.gate-existing").header(HttpHeaders.AUTHORIZATION, AUTH))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].accountId").value(existing.accountId().toString()))
                    .andExpect(jsonPath("$.items[0].profileTypes").isEmpty());
            String body = """
                    {"profiles":[{"profileType":"staff","profileId":"%d"}],"reason":"Gate check"}
                    """.formatted(staff);
            for (var request : List.of(
                    get(BASE + "/ho-so-chua-gan").param("accountId", fresh.toString()).param("profileType", "staff"),
                    post(BASE + "/nguoi-dung").header("Idempotency-Key", UUID.randomUUID())
                            .content("{\"accountId\":\"" + fresh + "\",\"fullName\":\"Test\"," + body.substring(1)),
                    patch(target).header(HttpHeaders.IF_MATCH, tag).content(body))) {
                ctx.mvc()
                        .perform(
                                request.header(HttpHeaders.AUTHORIZATION, AUTH).contentType(MediaType.APPLICATION_JSON))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"))
                        .andExpect(jsonPath("$.authzAction").value("NONE"));
            }
            assertThat(db.queryForObject("SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=?", Long.class, staff))
                    .isNull();
        });
    }

    @Test
    void credentialsAreNotPassedToTheSpringBodyLoggerAndInvalidUtf8IsRejected() throws Exception {
        withSavepointRollback(source, mapper, ctx -> {
            var actor = createVerifiedUser(ctx.jdbc(), role, ctx.issuer(), "input-admin", true, false, true);
            insertCanonicalGrant(ctx.jdbc(), actor.userId(), "admin_ctsv", "CTSV");
            ctx.setActor(actor);
            var logger = (Logger) LoggerFactory.getLogger(RequestResponseBodyMethodProcessor.class);
            var appender = new ListAppender<ILoggingEvent>();
            var original = logger.getLevel();
            boolean additive = logger.isAdditive();
            appender.start();
            logger.setAdditive(false);
            logger.addAppender(appender);
            logger.setLevel(Level.TRACE);
            try {
                var input = """
                        {"initialPassword":"%s","tab":"system","username":"log-test","fullName":"Synthetic","reason":"UTF8 check"}
                        """;
                String marker = UUID.randomUUID().toString();
                ctx.mvc()
                        .perform(post(USERS + "/tai-khoan").header(HttpHeaders.AUTHORIZATION, AUTH)
                                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                                .content(input.formatted(marker)))
                        .andExpect(status().isCreated());
                assertThat(appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains(marker)))
                        .isFalse();
                byte[] bytes = input.formatted("#").getBytes(StandardCharsets.UTF_8);
                bytes[input.indexOf("%s")] = (byte) 0xff;
                ctx.mvc()
                        .perform(post(USERS + "/tai-khoan").header(HttpHeaders.AUTHORIZATION, AUTH)
                                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                                .content(bytes))
                        .andExpect(status().isBadRequest());
            } finally {
                logger.setLevel(original);
                logger.setAdditive(additive);
                logger.detachAppender(appender);
                appender.stop();
            }
        });
    }
}
