package pbl6.ctsv.foundation.authz.admin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthAdminGuardHook.PreMutationSnapshot;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.CreateIdentityCommand;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentityDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentitySummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ProfileAttachment;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnactivatedAccountResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnboundProfileResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UpdateIdentityCommand;

/**
 * Group L1A (§5.4) application service: L1 identity directory, User Picker, unactivated Auth accounts,
 * verified unbound source profiles, 1-TX activation (POST /nguoi-dung), and CAS identity updates (PATCH /nguoi-dung/{id}).
 */
public final class AuthzIdentityAdminService {

    private static final String IDENTITIES_PATH_TEMPLATE = AuthzAdminHttp.BASE_PATH + "/nguoi-dung";

    private record ParsedProfiles(Long staffId, Long studentId) {
        List<Map<String, String>> toFingerprintList() {
            var list = new ArrayList<Map<String, String>>(2);
            if (staffId != null) {
                list.add(Map.of("profileType", AuthzIdentityAdminReadModel.PROFILE_STAFF, "profileId", Long.toString(staffId)));
            }
            if (studentId != null) {
                list.add(Map.of("profileType", AuthzIdentityAdminReadModel.PROFILE_STUDENT, "profileId", Long.toString(studentId)));
            }
            return list;
        }
    }

    private record ProfileSourceRow(long id, Long ownerUserId, String sourceSystem, String sourceId) {}

    private final JdbcTemplate jdbc;
    private final AuthIdentityReadPort authReadPort;
    private final AdminProtectionGuard adminGuard;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;
    private final AuthzIdentityAdminReadModel readModel;

    public AuthzIdentityAdminService(
            JdbcTemplate jdbc,
            AuthIdentityReadPort authReadPort,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support) {
        this.jdbc = jdbc;
        this.authReadPort = authReadPort;
        this.adminGuard = adminGuard;
        this.support = support;
        this.http = support.http();
        this.readModel = new AuthzIdentityAdminReadModel(jdbc, authReadPort, support);
    }

    public PageResponse<IdentitySummaryResponse> listIdentities(
            ActorSession actor,
            String keyword,
            Boolean active,
            String profileType,
            Integer page,
            Integer size) {
        return support.executeAuthorizedRead(
                actor, () -> listIdentitiesInAuthorizedReadTx(keyword, active, profileType, page, size));
    }

    PageResponse<IdentitySummaryResponse> listIdentitiesInAuthorizedReadTx(
            String keyword,
            Boolean active,
            String profileType,
            Integer page,
            Integer size) {
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        String parsedProfileType = AuthzIdentityAdminReadModel.parseOptionalProfileType(profileType);
        String keywordPattern = http.escapeLikePrefix(keyword);
        return readModel.queryIdentitiesPage(keywordPattern, active, parsedProfileType, pageNum, pageSize);
    }

    public AdminResult<IdentityDetailResponse> getIdentity(ActorSession actor, long userId) {
        return support.executeAuthorizedRead(actor, () -> getIdentityInAuthorizedReadTx(userId));
    }

    AdminResult<IdentityDetailResponse> getIdentityInAuthorizedReadTx(long userId) {
        var row = readModel.findIdentityRow(userId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng CTSV."));
        var detail = readModel.toDetail(row, support.findVerifiedAccountSubjects(userId));
        return AdminResult.ok(detail, detail.etag());
    }

    public HasNextPageResponse<UnactivatedAccountResponse> listUnactivatedAccounts(
            ActorSession actor, String keyword, Integer page, Integer size) {
        return support.executeAuthorizedRead(
                actor, () -> listUnactivatedAccountsInAuthorizedReadTx(keyword, page, size));
    }

    HasNextPageResponse<UnactivatedAccountResponse> listUnactivatedAccountsInAuthorizedReadTx(
            String keyword, Integer page, Integer size) {
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        return readModel.queryUnactivatedAccounts(keyword, pageNum, pageSize);
    }

    public PageResponse<UnboundProfileResponse> listUnboundProfiles(
            ActorSession actor, UUID accountId, String profileType, String keyword, Integer page, Integer size) {
        return support.executeAuthorizedRead(
                actor, () -> listUnboundProfilesInAuthorizedReadTx(accountId, profileType, keyword, page, size));
    }

    PageResponse<UnboundProfileResponse> listUnboundProfilesInAuthorizedReadTx(
            UUID accountId, String profileType, String keyword, Integer page, Integer size) {
        String validType = AuthzIdentityAdminReadModel.requireProfileType(profileType);
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        String keywordPattern = http.escapeLikePrefix(keyword);
        return readModel.queryUnboundProfiles(accountId, validType, keywordPattern, pageNum, pageSize);
    }

    public AdminResult<IdentityDetailResponse> createIdentity(
            ActorSession actor, UUID idempotencyKey, CreateIdentityCommand cmd) {
        UUID accountId = http.parseUuid(cmd.accountIdRaw(), "accountId");
        String fullName = http.requireFullName(cmd.fullName());
        String email = http.requireNormalizedEmail(cmd.email());
        String reason = http.requireReason(cmd.reason());
        var parsedProfiles = validateProfileAttachments(cmd.profiles());

        var normalizedBody = new LinkedHashMap<String, Object>();
        normalizedBody.put("accountId", accountId.toString());
        normalizedBody.put("fullName", fullName);
        normalizedBody.put("email", email);
        normalizedBody.put("profiles", parsedProfiles.toFingerprintList());
        normalizedBody.put("reason", reason);
        String payloadHash = http.computeRequestFingerprint(
                "POST", IDENTITIES_PATH_TEMPLATE, Map.of(), Map.of(), normalizedBody);

        return support.executeInTx(() -> {
            // Check 3-layer live permission BEFORE receipt lookup
            support.requireLiveRolesManage(actor);
            var earlyReplay = support.lookupReceipt(
                    actor.userId(), "POST", IDENTITIES_PATH_TEMPLATE, idempotencyKey, payloadHash, IdentityDetailResponse.class);
            if (earlyReplay.isPresent()) {
                return earlyReplay.get();
            }

            // Lock order (§5.4.4): admin applock -> Auth account -> re-check live guard & receipt -> binding/email -> profiles
            adminGuard.acquireAdminGuardLock();
            var account = authReadPort.findAccountStateInCurrentTx(accountId, true)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy tài khoản Auth."));
            support.requireLiveRolesManage(actor);

            // Re-check receipt under lock to close concurrent same-key TOCTOU window
            var postLockReplay = support.lookupReceipt(
                    actor.userId(), "POST", IDENTITIES_PATH_TEMPLATE, idempotencyKey, payloadHash, IdentityDetailResponse.class);
            if (postLockReplay.isPresent()) {
                return postLockReplay.get();
            }

            if (!account.active() || !account.ctsvAccess()) {
                throw AuthzException.conflict(
                        "TARGET_ACCOUNT_DISABLED",
                        "Tài khoản Auth chưa đủ điều kiện kích hoạt",
                        "Tài khoản Auth đang bị khóa hoặc chưa được cấp quyền cổng ctsv.access.");
            }
            if (readModel.hasExistingBinding(accountId)) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Tài khoản đã được kích hoạt CTSV",
                        "Tài khoản Auth này đã được liên kết với một người dùng CTSV.");
            }
            if (readModel.emailExists(email, null)) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Email đã tồn tại",
                        "Địa chỉ email này đã được sử dụng bởi người dùng CTSV khác.");
            }

            var verifiedLinks = authReadPort.findVerifiedProfileLinksInCurrentTx(accountId);
            if (parsedProfiles.staffId() != null) {
                lockAndVerifyUnboundStaff(parsedProfiles.staffId(), verifiedLinks);
            }
            if (parsedProfiles.studentId() != null) {
                lockAndVerifyUnboundStudent(parsedProfiles.studentId(), verifiedLinks);
            }
            if (parsedProfiles.staffId() != null || parsedProfiles.studentId() != null) {
                // A finite grant can expire while waiting for a profile lock.
                support.requireLiveRolesManage(actor);
            }

            Long newUserId = jdbc.queryForObject(
                    """
                    SET NOCOUNT ON;
                    DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                    INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong, thoi_diem_tao, thoi_diem_cap_nhat, authz_version)
                    VALUES (?, ?, 1, @now, @now, 0);
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """,
                    Long.class,
                    fullName,
                    email);
            if (newUserId == null) {
                throw AuthzException.unavailable();
            }

            jdbc.update(
                    """
                    DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                    INSERT dbo.dinh_danh_dang_nhap(
                        nguoi_dung_id, ma_nha_cung_cap, ma_chu_the_dang_nhap, thoi_diem_xac_minh, thoi_diem_tao)
                    VALUES (?, ?, ?, @now, @now)
                    """,
                    newUserId,
                    support.trustedIssuer(),
                    accountId.toString());

            attachProfiles(newUserId, parsedProfiles.staffId(), parsedProfiles.studentId());

            var createdRow = readModel.findIdentityRow(newUserId).orElseThrow(AuthzException::unavailable);
            var accountIds = support.findVerifiedAccountSubjects(newUserId);
            var detail = readModel.toDetail(createdRow, accountIds);
            String location = IDENTITIES_PATH_TEMPLATE + "/" + newUserId;

            support.insertAudit(
                    actor.userId(),
                    "IDENTITY",
                    Long.toString(newUserId),
                    "IDENTITY_CREATE",
                    null,
                    AuthzIdentityAdminReadModel.identityAuditSnapshot(createdRow),
                    reason,
                    idempotencyKey);
            support.storeCompletedReceipt(
                    actor.userId(), "POST", IDENTITIES_PATH_TEMPLATE, idempotencyKey, payloadHash,
                    201, detail.etag(), location, detail);

            return AdminResult.created(detail, detail.etag(), location, null);
        });
    }

    public AdminResult<IdentityDetailResponse> updateIdentity(
            ActorSession actor, long userId, String ifMatch, UpdateIdentityCommand cmd) {
        http.requireStrongIfMatch(ifMatch);
        String reason = http.requireReason(cmd.reason());
        if (!cmd.hasFullName() && !cmd.hasEmail() && !cmd.hasActive() && !cmd.hasProfiles()) {
            throw AuthzException.validation(
                    "Cần cung cấp ít nhất một trường cần cập nhật.",
                    List.of(new FieldError("body", "Không có trường thay đổi nào được gửi.", "VALIDATION_ERROR")));
        }

        String nextFullNameInput = cmd.hasFullName() ? http.requireFullName(cmd.fullName()) : null;
        String nextEmailInput = cmd.hasEmail() ? http.requireNormalizedEmail(cmd.email()) : null;
        if (cmd.hasActive() && cmd.active() == null) {
            throw AuthzException.validation(
                    "Trường active không hợp lệ.",
                    List.of(new FieldError("active", "active phải là true hoặc false.", "VALIDATION_ERROR")));
        }
        ParsedProfiles requestedProfiles = cmd.hasProfiles()
                ? validateProfileAttachments(cmd.profiles())
                : new ParsedProfiles(null, null);

        return support.executeInTx(() -> {
            support.requireLiveRolesManage(actor);
            List<UUID> verifiedAccounts = List.of();
            PreMutationSnapshot beforeAdminSnapshot = null;
            if (cmd.hasActive() || cmd.hasProfiles()) {
                adminGuard.acquireAdminGuardLock();
                verifiedAccounts = support.findVerifiedAccountUuids(userId);
                adminGuard.lockAccountsThenUsers(verifiedAccounts, List.of(userId));
                if (cmd.hasActive()) {
                    beforeAdminSnapshot = adminGuard.captureAdminCtsvSnapshotBeforeAuthMutation();
                }
            } else {
                adminGuard.lockUsersAscending(List.of(userId));
            }
            support.requireLiveRolesManage(actor);

            var beforeRow = readModel.findIdentityRow(userId)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng CTSV."));
            var accountIds = support.findVerifiedAccountSubjects(userId);
            http.verifyIfMatch(ifMatch, readModel.computeIdentityEtag(beforeRow, accountIds));

            // Validate profile attachments: first-time attach only; forbid detach, replace, or reassign
            Long staffToAttach = null;
            Long studentToAttach = null;
            if (cmd.hasProfiles()) {
                if (cmd.profiles().isEmpty() && (beforeRow.staffId() != null || beforeRow.studentId() != null)) {
                    throw AuthzException.validation(
                            "Không hỗ trợ gỡ hồ sơ đã gắn khỏi người dùng.",
                            List.of(new FieldError("profiles", "Không được gỡ hồ sơ hiện có.", "VALIDATION_ERROR")));
                }
                if (requestedProfiles.staffId() != null) {
                    if (beforeRow.staffId() != null) {
                        if (!beforeRow.staffId().equals(requestedProfiles.staffId())) {
                            throw AuthzException.validation(
                                    "Không hỗ trợ thay đổi hoặc chuyển hồ sơ cán bộ đã gắn.",
                                    List.of(new FieldError("profiles", "Người dùng đã có hồ sơ cán bộ.", "VALIDATION_ERROR")));
                        }
                    } else {
                        staffToAttach = requestedProfiles.staffId();
                    }
                }
                if (requestedProfiles.studentId() != null) {
                    if (beforeRow.studentId() != null) {
                        if (!beforeRow.studentId().equals(requestedProfiles.studentId())) {
                            throw AuthzException.validation(
                                    "Không hỗ trợ thay đổi hoặc chuyển hồ sơ sinh viên đã gắn.",
                                    List.of(new FieldError("profiles", "Người dùng đã có hồ sơ sinh viên.", "VALIDATION_ERROR")));
                        }
                    } else {
                        studentToAttach = requestedProfiles.studentId();
                    }
                }
            }

            if (staffToAttach != null || studentToAttach != null) {
                var allVerifiedLinks = collectVerifiedLinksForAccounts(verifiedAccounts);
                if (staffToAttach != null) {
                    lockAndVerifyUnboundStaff(staffToAttach, allVerifiedLinks);
                }
                if (studentToAttach != null) {
                    lockAndVerifyUnboundStudent(studentToAttach, allVerifiedLinks);
                }
            }

            String finalFullName = cmd.hasFullName() ? nextFullNameInput : beforeRow.fullName();
            String finalEmail = cmd.hasEmail() ? nextEmailInput : beforeRow.email();
            boolean finalActive = cmd.hasActive() ? cmd.active() : beforeRow.active();

            boolean changed = !Objects.equals(finalFullName, beforeRow.fullName())
                    || !Objects.equals(finalEmail, beforeRow.email())
                    || finalActive != beforeRow.active()
                    || staffToAttach != null
                    || studentToAttach != null;
            if (!changed) {
                var detail = readModel.toDetail(beforeRow, accountIds);
                return AdminResult.ok(detail, detail.etag(), null);
            }

            if (cmd.hasEmail() && !finalEmail.equalsIgnoreCase(beforeRow.email()) && readModel.emailExists(finalEmail, userId)) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Email đã tồn tại",
                        "Địa chỉ email này đã được sử dụng bởi người dùng CTSV khác.");
            }

            if (staffToAttach != null || studentToAttach != null) {
                support.requireLiveRolesManage(actor);
            }
            // CAS on nguoi_dung.authz_version (no extra column added)
            int updated = jdbc.update(
                    """
                    UPDATE dbo.nguoi_dung
                    SET ho_ten = ?,
                        dia_chi_email = ?,
                        dang_hoat_dong = ?,
                        authz_version = authz_version + 1,
                        thoi_diem_cap_nhat = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
                    WHERE id = ?
                      AND authz_version = ?
                      AND thoi_diem_xoa IS NULL
                    """,
                    finalFullName,
                    finalEmail,
                    finalActive ? 1 : 0,
                    userId,
                    beforeRow.authzVersion());
            if (updated != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }

            attachProfiles(userId, staffToAttach, studentToAttach);

            if (cmd.hasActive() && !finalActive) {
                adminGuard.verifyAdminCtsvInvariant(actor.userId(), Set.of(userId), beforeAdminSnapshot);
            }

            var afterRow = readModel.findIdentityRow(userId).orElseThrow(AuthzException::unavailable);
            var afterAccounts = support.findVerifiedAccountSubjects(userId);
            var detail = readModel.toDetail(afterRow, afterAccounts);

            support.insertAudit(
                    actor.userId(),
                    "IDENTITY",
                    Long.toString(userId),
                    "IDENTITY_UPDATE",
                    AuthzIdentityAdminReadModel.identityAuditSnapshot(beforeRow),
                    AuthzIdentityAdminReadModel.identityAuditSnapshot(afterRow),
                    reason,
                    UUID.randomUUID());

            return AdminResult.ok(detail, detail.etag(), userId == actor.userId() ? afterRow.authzVersion() : null);
        });
    }

    private void attachProfiles(long userId, Long staffId, Long studentId) {
        if (staffId != null) {
            int attached = jdbc.update(
                    "UPDATE dbo.can_bo SET nguoi_dung_id = ? WHERE id = ? AND nguoi_dung_id IS NULL",
                    userId,
                    staffId);
            if (attached != 1) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Hồ sơ cán bộ đã được gắn",
                        "Hồ sơ cán bộ đã thuộc về người dùng CTSV khác.");
            }
        }
        if (studentId != null) {
            int attached = jdbc.update(
                    "UPDATE dbo.sinh_vien SET nguoi_dung_id = ? WHERE id = ? AND nguoi_dung_id IS NULL AND thoi_diem_xoa IS NULL",
                    userId,
                    studentId);
            if (attached != 1) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Hồ sơ sinh viên đã được gắn",
                        "Hồ sơ sinh viên đã thuộc về người dùng CTSV khác.");
            }
        }
    }

    private void lockAndVerifyUnboundStaff(long staffId, List<VerifiedProfileLink> verifiedLinks) {
        var rows = jdbc.query(
                """
                SELECT c.id, c.nguoi_dung_id, h.ma AS source_system, c.ma_dinh_danh_ben_ngoai AS source_id
                FROM dbo.can_bo c WITH (UPDLOCK, HOLDLOCK)
                LEFT JOIN dbo.he_thong_ngoai h ON h.id = c.he_thong_nguon_id
                WHERE c.id = ?
                """,
                (rs, n) -> new ProfileSourceRow(
                        rs.getLong("id"),
                        rs.getObject("nguoi_dung_id") == null ? null : rs.getLong("nguoi_dung_id"),
                        rs.getString("source_system"),
                        rs.getString("source_id")),
                staffId);
        if (rows.isEmpty()) {
            throw AuthzAdminHttp.notFound("Không tìm thấy hồ sơ cán bộ.");
        }
        verifyUnboundAndLinked(rows.getFirst(), AuthzIdentityAdminReadModel.PROFILE_STAFF, verifiedLinks);
    }

    private void lockAndVerifyUnboundStudent(long studentId, List<VerifiedProfileLink> verifiedLinks) {
        var rows = jdbc.query(
                """
                SELECT s.id, s.nguoi_dung_id, h.ma AS source_system, s.ma_dinh_danh_ben_ngoai AS source_id
                FROM dbo.sinh_vien s WITH (UPDLOCK, HOLDLOCK)
                LEFT JOIN dbo.he_thong_ngoai h ON h.id = s.he_thong_nguon_id
                WHERE s.id = ? AND s.thoi_diem_xoa IS NULL
                """,
                (rs, n) -> new ProfileSourceRow(
                        rs.getLong("id"),
                        rs.getObject("nguoi_dung_id") == null ? null : rs.getLong("nguoi_dung_id"),
                        rs.getString("source_system"),
                        rs.getString("source_id")),
                studentId);
        if (rows.isEmpty()) {
            throw AuthzAdminHttp.notFound("Không tìm thấy hồ sơ sinh viên.");
        }
        verifyUnboundAndLinked(rows.getFirst(), AuthzIdentityAdminReadModel.PROFILE_STUDENT, verifiedLinks);
    }

    private static void verifyUnboundAndLinked(
            ProfileSourceRow row, String profileType, List<VerifiedProfileLink> verifiedLinks) {
        if (row.ownerUserId() != null) {
            throw AuthzException.conflict(
                    "BUSINESS_STATE_CONFLICT",
                    "Hồ sơ nguồn đã có chủ sở hữu",
                    "Hồ sơ nguồn này đã được gắn cho một người dùng CTSV khác.");
        }
        if (row.sourceSystem() == null || row.sourceId() == null || row.sourceId().isBlank()) {
            throw AuthzException.conflict(
                    "BUSINESS_STATE_CONFLICT",
                    "Hồ sơ thiếu nguồn gốc ánh xạ",
                    "Hồ sơ nguồn chưa có thông tin nguồn gốc xác minh hợp lệ.");
        }
        boolean matched = verifiedLinks.stream().anyMatch(link ->
                profileType.equals(link.profileType())
                        && row.sourceSystem().equals(link.sourceSystem())
                        && row.sourceId().equals(link.sourceId()));
        if (!matched) {
            throw AuthzException.conflict(
                    "BUSINESS_STATE_CONFLICT",
                    "Hồ sơ chưa khớp liên kết Auth đã xác minh",
                    "Hồ sơ nguồn không khớp LienKetHoSo hiện hành đã xác minh cho tài khoản này.");
        }
    }

    private List<VerifiedProfileLink> collectVerifiedLinksForAccounts(List<UUID> accountIds) {
        var links = new ArrayList<VerifiedProfileLink>();
        for (UUID accountId : accountIds) {
            links.addAll(authReadPort.findVerifiedProfileLinksInCurrentTx(accountId));
        }
        return links;
    }

    private static ParsedProfiles validateProfileAttachments(List<ProfileAttachment> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            return new ParsedProfiles(null, null);
        }
        Long staffId = null;
        Long studentId = null;
        for (var item : profiles) {
            if (item == null || item.profileId() <= 0) {
                throw AuthzException.validation(
                        "Thông tin hồ sơ đính kèm không hợp lệ.",
                        List.of(new FieldError("profiles", "profileId phải là số nguyên dương.", "VALIDATION_ERROR")));
            }
            String type = AuthzIdentityAdminReadModel.requireProfileType(item.profileType());
            if (AuthzIdentityAdminReadModel.PROFILE_STAFF.equals(type)) {
                if (staffId != null) {
                    throw AuthzException.validation(
                            "Chỉ được đính kèm tối đa một hồ sơ cán bộ.",
                            List.of(new FieldError("profiles", "Trùng loại hồ sơ staff.", "VALIDATION_ERROR")));
                }
                staffId = item.profileId();
            } else {
                if (studentId != null) {
                    throw AuthzException.validation(
                            "Chỉ được đính kèm tối đa một hồ sơ sinh viên.",
                            List.of(new FieldError("profiles", "Trùng loại hồ sơ student.", "VALIDATION_ERROR")));
                }
                studentId = item.profileId();
            }
        }
        return new ParsedProfiles(staffId, studentId);
    }
}
