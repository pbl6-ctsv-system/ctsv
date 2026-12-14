package pbl6.ctsv.foundation.authz.admin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthUserManagementPort.PreparedPassword;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPage;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.BatchItem;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.BatchResult;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.CompactPreview;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Preview;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Query;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Reconciled;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Result;
import pbl6.ctsv.foundation.authz.admin.UserAdminReadModel.Candidate;
import pbl6.ctsv.foundation.authz.admin.UserAdminReadModel.Profile;

import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.conflict;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.invalid;
import static pbl6.ctsv.foundation.authz.admin.UserAdminService.authCall;

/** No campaign state. The unit of commit, audit and recovery is one profile. */
final class UserBatchService {
    private static final Set<String> CONFLICTS = Set.of("USERNAME_CONFLICT", "EMAIL_INVALID", "EMAIL_CONFLICT",
            "LINK_CONFLICT");
    private static final Set<String> MISSING = Set.of("MISSING_CODE", "INVALID_CODE", "MISSING_NAME",
            "MISSING_SOURCE_ID");
    private final UserAdminService admin;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    UserBatchService(UserAdminService admin) {
        this.admin = admin;
        this.support = admin.support;
        this.http = admin.http;
    }

    private static String group(Candidate candidate) {
        if (candidate.protectedTarget()) {
            return "EXISTING";
        }
        if (!Collections.disjoint(candidate.issues(), CONFLICTS)) {
            return "CONFLICT";
        }
        if (!"NO_ACCOUNT".equals(candidate.status())) {
            return "EXISTING";
        }
        if (!Collections.disjoint(candidate.issues(), MISSING)) {
            return "MISSING_DATA";
        }
        return candidate.eligible() ? "ELIGIBLE" : "OUT_OF_SCOPE";
    }

    private String version(Profile profile, VerifiedSourceContext source, Object link) {
        return http.computeStrongEtag("ctsv-profile", List.of(profile, source.sourceId(), source.sourceEpoch(), link));
    }

    Preview preview(ActorSession actor, Query q, Set<Long> selected, String mode) {
        return readPreview(actor, q, selected, mode, false).result();
    }

    CompactPreview compactPreview(ActorSession actor, Query q, Set<Long> selected, String mode) {
        return readPreview(actor, q, selected, mode, true).compactResult();
    }

    private PreviewPage readPreview(ActorSession actor, Query q, Set<Long> selected, String mode, boolean compact) {
        return support.executeInReadTx(() -> {
            var source = support.source(UserAdminService.resources(q.tab(), true));
            support.requireLiveUsersManage(actor);
            var page = new PreviewPage(q, source, mode, compact);
            admin.users.forEachCandidate(q, source, selected, page::accept);
            if (!selected.isEmpty() && page.total != selected.size()) {
                throw AuthzAdminHttp.notFound("Có hồ sơ không còn tồn tại. Vui lòng chọn lại.");
            }
            return page;
        });
    }

    // Preserve the first occurrence until the last profile has been checked for email conflicts.
    private record FirstEmail(long ordinal, String group) {}

    private final class PreviewPage {
        private final Query query;
        private final VerifiedSourceContext source;
        private final long offset;
        private final int limit;
        private final Map<String, FirstEmail> emails = new HashMap<>();
        private final Map<String, Long> counts = new LinkedHashMap<>();
        private final List<Map<String, Object>> rows = new ArrayList<>();
        private long total;
        private String token;

        PreviewPage(Query query, VerifiedSourceContext source, String mode, boolean compact) {
            this.query = query;
            this.source = source;
            offset = compact ? 0 : (long) query.page() * query.size();
            limit = compact ? Integer.MAX_VALUE : query.size();
            token = http.computeStrongEtag("ctsv-batch", List.of(query.tab(), mode));
            for (String group : List.of("CONFLICT", "EXISTING", "MISSING_DATA", "OUT_OF_SCOPE", "ELIGIBLE")) {
                counts.put(group, 0L);
            }
        }

        void accept(Candidate candidate) {
            if (query.status() != null && !query.status().equals(candidate.status())) {
                return;
            }
            var p = candidate.profile();
            var row = new LinkedHashMap<String, Object>();
            row.put("profileId", Long.toString(p.id()));
            row.put("group", group(candidate));
            long corrected = -1;
            if (!candidate.protectedTarget()) {
                row.put("issues", candidate.issues());
                row.put("status", candidate.status());
                row.put("etag", version(p, source, candidate.account() == null ? "UNBOUND" : candidate.account()));
                corrected = checkEmail(candidate, row);
            }
            counts.merge((String) row.get("group"), 1L, Long::sum);
            // The chain includes any retroactive change, even if its row is outside this page.
            token = http.computeStrongEtag("ctsv-batch-row", List.of(token, row, corrected));
            if (total >= offset && rows.size() < limit) {
                rows.add(row);
            }
            total++;
        }

        private long checkEmail(Candidate candidate, Map<String, Object> row) {
            String email = candidate.profile().email();
            if (!"NO_ACCOUNT".equals(candidate.status()) || email == null || email.isBlank()
                    || candidate.issues().contains("EMAIL_INVALID") || candidate.issues().contains("EMAIL_CONFLICT")) {
                return -1;
            }
            String key = http.requireNormalizedEmail(email);
            var first = emails.putIfAbsent(key, new FirstEmail(total, (String) row.get("group")));
            if (first == null) {
                return -1;
            }
            emailConflict(row);
            if (first.ordinal() >= 0) {
                counts.merge(first.group(), -1L, Long::sum);
                counts.merge("CONFLICT", 1L, Long::sum);
                long index = first.ordinal() - offset;
                if (index >= 0 && index < rows.size()) {
                    emailConflict(rows.get((int) index));
                }
                emails.put(key, new FirstEmail(-1, "CONFLICT"));
            }
            return first.ordinal();
        }

        private void emailConflict(Map<String, Object> row) {
            var updated = new ArrayList<Object>((List<?>) row.get("issues"));
            updated.add("EMAIL_CONFLICT");
            row.put("issues", updated);
            row.put("group", "CONFLICT");
            row.put("etag", http.computeStrongEtag("ctsv-email-conflict", row.get("etag")));
        }

        CompactPreview compactResult() {
            var eligible = new ArrayList<Map<String, Object>>();
            var excluded = new ArrayList<Map<String, Object>>();
            for (var row : rows) {
                if ("ELIGIBLE".equals(row.get("group"))) {
                    eligible.add(Map.of("profileId", row.get("profileId"), "etag", row.get("etag")));
                } else {
                    var item = new LinkedHashMap<String, Object>();
                    item.put("profileId", row.get("profileId"));
                    item.put("group", row.get("group"));
                    if (row.get("issues") instanceof List<?> issues && !issues.isEmpty()) {
                        item.put("issues", issues);
                    }
                    excluded.add(item);
                }
            }
            return new CompactPreview(total, counts, token, eligible, excluded);
        }

        Preview result() {
            return new Preview(total, counts, token,
                    new HasNextPage(query.page(), query.size(), offset + query.size() < total), rows);
        }
    }

    private record Receipt(String tab, Result result) {}

    private record Command(ActorSession actor, String tab, String mode, String reason) {}

    BatchResult create(ActorSession actor, String tab, List<BatchItem> items, String mode, String sharedPassword,
            String rawReason) {
        var command = new Command(actor, tab, mode, http.requireReason(rawReason));
        if (mode.equals("SHARED")) {
            try {
                admin.auth.validatePassword(sharedPassword);
            } catch (AuthFailure failure) {
                if (!"PASSWORD_INVALID".equals(failure.code())) {
                    throw failure;
                }
                throw invalid("sharedPassword");
            }
        }
        var results = new ArrayList<Result>();
        for (var item : items) {
            try {
                results.add(process(command, item, sharedPassword));
            } catch (AuthzException failure) {
                if (failure.status() == 401 || failure.status() == 403 || failure.status() >= 500) {
                    throw failure;
                }
                results.add(result(item, "FAILED", failure.errorCode(), null));
            }
        }
        long created = results.stream().filter(r -> r.outcome().equals("CREATED")).count();
        long skipped = results.stream().filter(r -> r.outcome().equals("SKIPPED")).count();
        return new BatchResult(created, skipped, results.size() - created - skipped, results);
    }

    private Result process(Command command, BatchItem item, String sharedPassword) {
        String fingerprint = http.computeRequestFingerprint("POST", AuthzAdminHttp.BATCH_PATH, Map.of(), Map.of(),
                List.of(command.tab(), item.profileId(), item.etag(), command.mode(), command.reason()));
        String login = support.executeInReadTx(() -> preflight(command, item));
        PreparedPassword password = login == null ? null
                : authCall(() -> admin.auth.prepare(command.mode().equals("SHARED") ? sharedPassword : login));
        return support.executeInTx(() -> write(command, item, fingerprint, login, password));
    }

    private String preflight(Command command, BatchItem item) {
        var source = support.source(UserAdminService.resources(command.tab(), true));
        support.requireLiveUsersManageForRead(command.actor());
        var p = admin.users.find(command.tab(), item.profileId(), false);
        if (p == null || p.owner() != null || !version(p, source, "UNBOUND").equals(item.etag())
                || !admin.users.creationIssues(p, source).isEmpty()) {
            return null;
        }
        return authCall(() -> admin.auth.username(p.code()));
    }

    private Result write(Command command, BatchItem item, String fingerprint, String login, PreparedPassword password) {
        var actor = command.actor();
        var source = support.source(UserAdminService.resources(command.tab(), true));
        admin.startWrite(actor);
        var existing = support.lookupReceipt(actor.userId(), "POST", AuthzAdminHttp.BATCH_PATH, item.requestId(),
                fingerprint, Receipt.class);
        if (existing.isPresent()) {
            var prior = existing.get().body().result();
            admin.lockReplay(actor, prior.accountId());
            return prior.replay();
        }
        UUID target = UUID.randomUUID();
        admin.lockCreationOnly(actor, target);
        var p = admin.users.find(command.tab(), item.profileId(), true);
        support.requireLiveUsersManage(actor);
        if (p == null) {
            return result(item, "SKIPPED", "STALE_PROFILE", null);
        }
        if (p.owner() != null || admin.auth.linkTaken(p.link())) {
            return result(item, "SKIPPED", "EXISTING", null);
        }
        if (!version(p, source, "UNBOUND").equals(item.etag())) {
            return result(item, "SKIPPED", "STALE_PROFILE", null);
        }
        var issues = admin.users.profileIssues(p, source);
        if (!issues.isEmpty()) {
            return result(item, "SKIPPED", issues.getFirst(), null);
        }
        if (password == null || !admin.auth.username(p.code()).equals(login)) {
            return result(item, "SKIPPED", "STALE_PROFILE", null);
        }
        String email = p.email() == null || p.email().isBlank() ? null : http.requireNormalizedEmail(p.email());
        admin.provision(actor, target, p, login, null, email, password, command.reason(), item.requestId());
        var success = result(item, "CREATED", null, target);
        support.storeCompletedReceipt(actor.userId(), "POST", AuthzAdminHttp.BATCH_PATH, item.requestId(), fingerprint,
                200, null, null, new Receipt(command.tab(), success));
        return success;
    }

    private static Result result(BatchItem item, String outcome, String code, UUID accountId) {
        return new Result(item.requestId(), Long.toString(item.profileId()), outcome, code, accountId, false);
    }

    Map<String, List<Reconciled>> reconcile(ActorSession actor, String tab, List<BatchItem> items) {
        return support.executeUserRead(actor, () -> {
            var keys = items.stream().map(BatchItem::requestId).toList();
            var receipts = support.recorded(actor.userId(), AuthzAdminHttp.BATCH_PATH, keys, Receipt.class);
            var accounts = new HashSet<UUID>();
            receipts.values().forEach(r -> accounts.add(r.result().accountId()));
            var visible = admin.users.visibleReceiptAccounts(accounts);
            var results = new ArrayList<Reconciled>();
            for (var item : items) {
                var receipt = receipts.get(item.requestId());
                String id = Long.toString(item.profileId());
                Result recorded = receipt == null ? null : receipt.result();
                boolean match = recorded != null && receipt.tab().equals(tab) && id.equals(recorded.profileId())
                        && item.requestId().equals(recorded.requestId()) && visible.contains(recorded.accountId());
                results.add(
                        match ? new Reconciled(item.requestId(), id, "RECORDED", recorded.outcome(), recorded.code())
                                : new Reconciled(item.requestId(), id, "UNKNOWN", null, null));
            }
            return Map.of("results", results);
        });
    }
}
