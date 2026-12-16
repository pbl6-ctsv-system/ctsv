package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPage;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ProfileAttachment;

final class UserAdminDtos {
    private UserAdminDtos() {
    }

    static final Set<String> TABS = Set.of("student", "staff", "system");
    static final List<String> STATUSES = List.of("ACTIVE", "LOCKED", "INCOMPLETE", "NO_ACCOUNT");

    record FilterQuery(String kind, Long id, Long facultyId, String keyword, int page, int size) {}

    record FilterOption(String id, String code, String name) {}

    record Query(String tab, String keyword, String status, Long classId, Long facultyId, Long cohortId,
            String studyStatus, Long unitId, String employmentStatus, String accountType, String profileType, int page, int size) {}

    record Page(List<Map<String, Object>> items, HasNextPage page, Map<String, Long> counts) {}

    record Create(String tab, Long profileId, String username, String fullName, String email, String initialPassword,
            String reason) {
        @Override
        public String toString() {
            return "Create[tab=" + tab + "]";
        }
    }

    record Complete(List<ProfileAttachment> profiles, String fullName, String email, String reason) {}

    record BatchItem(UUID requestId, long profileId, String etag) {}

    sealed interface PreviewResponse permits Preview, CompactPreview {}

    record CompactPreview(long total, Map<String, Long> counts, String selectionVersion,
            List<Map<String, Object>> eligible, List<Map<String, Object>> excluded) implements PreviewResponse {}

    record Preview(long total, Map<String, Long> counts, String selectionVersion, HasNextPage page,
            List<Map<String, Object>> rows) implements PreviewResponse {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Result(UUID requestId, String profileId, String outcome, String code, UUID accountId, boolean replayed) {
        Result replay() {
            return new Result(requestId, profileId, outcome, code, accountId, true);
        }
    }

    record BatchResult(long created, long skipped, long failed, List<Result> results) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Reconciled(UUID requestId, String profileId, String state, String outcome, String code) {}

    static AuthzException invalid(String field) {
        return AuthzException.validation("Dữ liệu không hợp lệ.",
                List.of(new FieldError(field, "Kiểm tra lại giá trị đã nhập.", "VALIDATION_ERROR")));
    }

    static AuthzException conflict() {
        return AuthzException.conflict("BUSINESS_STATE_CONFLICT", "Dữ liệu không còn phù hợp",
                "Hãy tải lại để kiểm tra tài khoản, hồ sơ và liên kết.");
    }
}
