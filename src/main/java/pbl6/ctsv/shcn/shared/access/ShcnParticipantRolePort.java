package pbl6.ctsv.shcn.shared.access;

import java.util.*;

/** SHCN-owned read boundary; caller supplies an authenticated user and owns the local transaction. */
public interface ShcnParticipantRolePort {
    record StudentClassIdentity(long studentId, long userId, String mssv, String hoTen, String maLop,
            String maKhoa, boolean laLopTruong) {
    }

    record ClassPresidentIdentity(long userId, long studentId, UUID accountId, String mssv, String hoTen,
            String email, String maLop) {
    }

    record StaffIdentity(long staffId, long userId, String maCb, String hoTen, String email) {
    }

    Optional<StudentClassIdentity> resolveStudentClass(long userId, String maHocKy);

    Map<String, List<ClassPresidentIdentity>> findActiveClassPresidentsByClasses(String maHocKy,
            Collection<String> maLops);

    Optional<StaffIdentity> resolveStaffIdentity(long userId);

    Set<String> resolveCurrentActiveHomeroomClasses(String maCb);

    Set<String> resolveFacultyRoleScopes(long userId, String permissionCode);

    /** Missing/ambiguous source metadata is a dependency failure, never an empty grant. */
    final class Failure extends RuntimeException {
        public Failure() {
            super("DEPENDENCY_UNAVAILABLE");
        }

        public int status() {
            return 503;
        }

        public String code() {
            return getMessage();
        }
    }
}
