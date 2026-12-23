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
import pbl6.ctsv.foundation.api.SigningIdentityMutationGuard;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActiveGrantFilter;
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

    private record ParsedProfiles(Long staffId, Long studentId) {
        Set<String> resources() {
            if (staffId == null) {
                return studentId == null ? Set.of() : Set.of("students");
            }
            return studentId == null ? Set.of("staff") : Set.of("staff","students");
        }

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
    private final List<SigningIdentityMutationGuard> signingGuards;

    public AuthzIdentityAdminService(
            JdbcTemplate jdbc,
            AuthIdentityReadPort authReadPort,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support,
            List<SigningIdentityMutationGuard> signingGuards) {
        this.jdbc = jdbc;
        this.authReadPort = authReadPort;
        this.adminGuard = adminGuard;
        this.support = support;
        this.http = support.http();
        this.readModel = new AuthzIdentityAdminReadModel(jdbc, authReadPort, support);
        this.signingGuards = List.copyOf(signingGuards);
    }

    PageResponse<IdentitySummaryResponse> listIdentitiesInAuthorizedReadTx(
            ActorSession actor, String keyword,
            Boolean active,
            String profileType,
            Integer page,
            Integer size,
            GrantRecipientRule.PickerScope scope,
            ActiveGrantFilter grants) {
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        String parsedProfileType = AuthzIdentityAdminReadModel.parseOptionalProfileType(profileType);
        String keywordPattern = http.escapeLikePrefix(keyword);
        return readModel.queryIdentitiesPage(support.visibility(actor), keywordPattern, active, parsedProfileType,
                pageNum, pageSize, scope, grants);
    }

    public AdminResult<IdentityDetailResponse> getIdentity(ActorSession actor, long userId) {
        return support.executeUserRead(actor, () -> getIdentityInAuthorizedReadTx(userId));
    }

    AdminResult<IdentityDetailResponse> getIdentityInAuthorizedReadTx(long userId) {
        var row = readModel.findIdentityRow(userId)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng CTSV."));
        var verifiedAccounts = support.managementAccounts(userId);
        support.requireOrdinaryAccounts(verifiedAccounts);
        var accountIds = verifiedAccounts.stream().map(UUID::toString).toList();
        var detail = readModel.toDetail(row, accountIds);
        return AdminResult.ok(detail, detail.etag());
    }

    HasNextPageResponse<UnactivatedAccountResponse> listUnactivatedAccountsInAuthorizedReadTx(
            String keyword, Integer page, Integer size) {
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        return readModel.queryUnactivatedAccounts(keyword, pageNum, pageSize);
    }

    public PageResponse<UnboundProfileResponse> listUnboundProfiles(
            ActorSession actor, UUID accountId, String profileType, String keyword, Integer page, Integer size) {
        String validType = AuthzIdentityAdminReadModel.requireProfileType(profileType);
        int pageNum = http.parsePage(page);
        int pageSize = http.parseSize(size);
        String keywordPattern = http.escapeLikePrefix(keyword);
        return support.executeInReadTx(() -> {
            var source = support.source(UserAdminService.resources(validType, false));
            support.requireLiveUsersManage(actor);
            return readModel.queryUnboundProfiles(accountId, validType, keywordPattern, pageNum, pageSize, source.sourceId());
        });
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
                "POST", AuthzAdminHttp.IDENTITIES_PATH, Map.of(), Map.of(), normalizedBody);

        return support.executeInTx(() -> {
            var source = support.source(parsedProfiles.resources());
            support.requireLiveUsersManage(actor);
            adminGuard.acquireAdminGuardLock();
            var accounts = support.lockAccountsAndBindings(List.of(actor.accountId(), accountId), List.of(actor.userId()));
            adminGuard.lockUsersAscending(List.of(actor.userId()));
            var account = accounts.get(accountId);
            if (account == null) {
                throw AuthzAdminHttp.notFound("Không tìm thấy tài khoản Auth.");
            }
            support.requireLiveUsersManage(actor);
            support.requireOrdinaryAccounts(List.of(accountId));
            var postLockReplay = support.lookupReceipt(
                    actor.userId(), "POST", AuthzAdminHttp.IDENTITIES_PATH, idempotencyKey, payloadHash,
                    IdentityDetailResponse.class);
            if (postLockReplay.isPresent()) {
                var replay = postLockReplay.get();
                support.requireOrdinaryAccounts(support.managementAccounts(Long.parseLong(replay.body().userId())));
                return replay;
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
                lockAndVerifyUnboundStaff(parsedProfiles.staffId(), verifiedLinks, source.sourceId());
            }
            if (parsedProfiles.studentId() != null) {
                lockAndVerifyUnboundStudent(parsedProfiles.studentId(), verifiedLinks, source.sourceId());
            }
            if (parsedProfiles.staffId() != null || parsedProfiles.studentId() != null) {
                // A finite grant can expire while waiting for a profile lock.
                support.requireLiveUsersManage(actor);
            }

            long newUserId = insertIdentity(accountId, fullName, email, parsedProfiles.staffId(), parsedProfiles.studentId());

            var createdRow = readModel.findIdentityRow(newUserId).orElseThrow(AuthzException::unavailable);
            var accountIds = support.findVerifiedAccountSubjects(newUserId);
            var detail = readModel.toDetail(createdRow, accountIds);
            String location = AuthzAdminHttp.IDENTITIES_PATH + "/" + newUserId;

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
                    actor.userId(), "POST", AuthzAdminHttp.IDENTITIES_PATH, idempotencyKey, payloadHash,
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
            var source = support.source(requestedProfiles.resources());
            support.requireLiveUsersManage(actor);
            adminGuard.acquireAdminGuardLock();
            var verifiedAccounts = support.managementAccounts(userId);
            var lockIds = new ArrayList<>(verifiedAccounts);
            lockIds.add(actor.accountId());
            var affected = List.of(actor.userId(),userId);
            support.lockAccountsAndBindings(lockIds, affected);
            adminGuard.lockUsersAscending(affected);
            support.requireLiveUsersManage(actor);
            if (!verifiedAccounts.equals(support.managementAccounts(userId))) {
                throw AuthzException.conflict("BUSINESS_STATE_CONFLICT", "Liên kết thay đổi", "Vui lòng tải lại danh tính.");
            }
            support.requireOrdinaryAccounts(verifiedAccounts);
            PreMutationSnapshot beforeAdminSnapshot = cmd.hasActive() && !cmd.active()
                    ? adminGuard.captureAdminCtsvSnapshotBeforeAuthMutation() : null;

            var beforeRow = readModel.findIdentityRow(userId)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy người dùng CTSV."));
            var accountIds = verifiedAccounts.stream().map(UUID::toString).toList();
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
                    lockAndVerifyUnboundStaff(staffToAttach, allVerifiedLinks, source.sourceId());
                }
                if (studentToAttach != null) {
                    lockAndVerifyUnboundStudent(studentToAttach, allVerifiedLinks, source.sourceId());
                }
            }

            String finalFullName = cmd.hasFullName() ? nextFullNameInput : beforeRow.fullName();
            String finalEmail = cmd.hasEmail() ? nextEmailInput : beforeRow.email();
            boolean finalActive = cmd.hasActive() ? cmd.active() : beforeRow.active();

            boolean signingIdentityChanged = !Objects.equals(finalFullName, beforeRow.fullName())
                    || !Objects.equals(finalEmail, beforeRow.email());
            boolean changed = signingIdentityChanged
                    || finalActive != beforeRow.active()
                    || staffToAttach != null
                    || studentToAttach != null;
            if (!changed) {
                var detail = readModel.toDetail(beforeRow, accountIds);
                return AdminResult.ok(detail, detail.etag(), null);
            }

            if (cmd.hasEmail() && finalEmail != null && !finalEmail.equalsIgnoreCase(beforeRow.email())
                    && readModel.emailExists(finalEmail, userId)) {
                throw AuthzException.conflict(
                        "BUSINESS_STATE_CONFLICT",
                        "Email đã tồn tại",
                        "Địa chỉ email này đã được sử dụng bởi người dùng CTSV khác.");
            }

            if (staffToAttach != null || studentToAttach != null) {
                support.requireLiveUsersManage(actor);
            }
            if (signingIdentityChanged && signingGuards.stream().anyMatch(guard -> guard.hasOpenSigningAttempt(userId))) {
                throw AuthzException.conflict("BUSINESS_STATE_CONFLICT", "Đang xử lý ký số",
                        "Chỉ có thể đổi họ tên hoặc email sau khi lượt ký của người dùng đã kết thúc.");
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
            var detail = readModel.toDetail(afterRow, accountIds);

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

    long insertIdentity(UUID accountId, String fullName, String email, Long staffId, Long studentId) {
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

        attachProfiles(newUserId, staffId, studentId);
        return newUserId;
    }

    void attachProfiles(long userId, Long staffId, Long studentId) {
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

    private void lockAndVerifyUnboundStaff(long staffId, List<VerifiedProfileLink> verifiedLinks, long sourceId) {
        var rows = jdbc.query(
                """
                SELECT c.id, c.nguoi_dung_id, h.ma AS source_system, c.ma_dinh_danh_ben_ngoai AS source_id
                FROM dbo.can_bo c WITH (UPDLOCK, HOLDLOCK)
                LEFT JOIN dbo.he_thong_ngoai h ON h.id = c.he_thong_nguon_id
                WHERE c.id = ? AND c.dang_hien_dien_nguon = 1 AND c.he_thong_nguon_id = ?
                """,
                (rs, n) -> new ProfileSourceRow(
                        rs.getLong("id"),
                        rs.getObject("nguoi_dung_id") == null ? null : rs.getLong("nguoi_dung_id"),
                        rs.getString("source_system"),
                        rs.getString("source_id")),
                staffId, sourceId);
        if (rows.isEmpty()) {
            throw AuthzAdminHttp.notFound("Không tìm thấy hồ sơ cán bộ.");
        }
        verifyUnboundAndLinked(rows.getFirst(), AuthzIdentityAdminReadModel.PROFILE_STAFF, verifiedLinks);
    }

    private void lockAndVerifyUnboundStudent(long studentId, List<VerifiedProfileLink> verifiedLinks, long sourceId) {
        var rows = jdbc.query(
                """
                SELECT s.id, s.nguoi_dung_id, h.ma AS source_system, s.ma_dinh_danh_ben_ngoai AS source_id
                FROM dbo.sinh_vien s WITH (UPDLOCK, HOLDLOCK)
                LEFT JOIN dbo.he_thong_ngoai h ON h.id = s.he_thong_nguon_id
                WHERE s.id = ? AND s.thoi_diem_xoa IS NULL AND s.dang_hien_dien_nguon = 1 AND s.he_thong_nguon_id = ?
                """,
                (rs, n) -> new ProfileSourceRow(
                        rs.getLong("id"),
                        rs.getObject("nguoi_dung_id") == null ? null : rs.getLong("nguoi_dung_id"),
                        rs.getString("source_system"),
                        rs.getString("source_id")),
                studentId, sourceId);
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
