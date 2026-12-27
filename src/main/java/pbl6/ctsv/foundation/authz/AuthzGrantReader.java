package pbl6.ctsv.foundation.authz;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrant;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrantSnapshot;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;

/** Pure JdbcTemplate reader for L1A identity and canonical (la_grant_chuan = 1) direct grants + DENY. */
public final class AuthzGrantReader {

    private final JdbcTemplate jdbc;

    public AuthzGrantReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record L1IdentityRecord(
            long userId,
            boolean active,
            boolean deleted,
            long authzVersion,
            Long studentId,
            Long staffId,
            String fullName) {

        public L1IdentityRecord(long userId,boolean active,boolean deleted,long authzVersion,Long studentId,Long staffId){
            this(userId,active,deleted,authzVersion,studentId,staffId,null);
        }

        public UserIdentity toUserIdentity() {
            return new UserIdentity(userId, studentId, staffId);
        }
    }

    /** Loads L1A identity bound to a verified Auth issuer + accountId without excluding disabled users. */
    public Optional<L1IdentityRecord> findVerifiedIdentity(String issuer, UUID accountId) {
        var rows = jdbc.query(
                """
                SELECT u.id,
                       COALESCE(NULLIF(LTRIM(RTRIM(u.ho_ten)),N''),sv.student_name,cb.staff_name) AS ho_ten,
                       u.dang_hoat_dong,
                       u.thoi_diem_xoa,
                       u.authz_version,
                       sv.student_id,
                       sv.student_count,
                       cb.staff_id,
                       cb.staff_count
                FROM dbo.dinh_danh_dang_nhap d
                JOIN dbo.nguoi_dung u ON u.id = d.nguoi_dung_id
                OUTER APPLY (
                    SELECT MIN(s.id) AS student_id, COUNT(*) AS student_count,
                           MIN(NULLIF(LTRIM(RTRIM(s.ho_ten)),N'')) AS student_name
                    FROM dbo.sinh_vien s
                    WHERE s.nguoi_dung_id = u.id AND s.thoi_diem_xoa IS NULL
                ) sv
                OUTER APPLY (
                    SELECT MIN(c.id) AS staff_id, COUNT(*) AS staff_count,
                           MIN(NULLIF(LTRIM(RTRIM(c.ho_ten)),N'')) AS staff_name
                    FROM dbo.can_bo c
                    WHERE c.nguoi_dung_id = u.id
                ) cb
                WHERE d.ma_nha_cung_cap = ?
                  AND d.ma_chu_the_dang_nhap = ?
                  AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                  AND d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = ?
                  AND d.thoi_diem_xac_minh IS NOT NULL
                """,
                (rs, rowNum) -> {
                    int studentCount = rs.getInt("student_count");
                    int staffCount = rs.getInt("staff_count");
                    if (studentCount > 1 || staffCount > 1) {
                        throw AuthzException.unavailable();
                    }
                    Long studentId = rs.getObject("student_id") == null ? null : rs.getLong("student_id");
                    Long staffId = rs.getObject("staff_id") == null ? null : rs.getLong("staff_id");
                    return new L1IdentityRecord(
                            rs.getLong("id"),
                            rs.getBoolean("dang_hoat_dong"),
                            rs.getObject("thoi_diem_xoa") != null,
                            rs.getLong("authz_version"),
                            studentId,
                            staffId,
                            rs.getString("ho_ten"));
                },
                issuer,
                accountId.toString(),
                issuer,
                accountId.toString());
        if (rows.size() > 1) {
            throw AuthzException.unavailable();
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    /** Reads canonical grants (la_grant_chuan = 1) and per-grant DENY rows for 1 user + 1 module in 1 query. */
    public DirectGrantSnapshot readDirectGrants(long userId, GrantModuleCode moduleCode) {
        var activeById = new LinkedHashMap<Long, MutableGrant>();
        boolean[] hasEnded = {false};

        jdbc.query(
                """
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                SELECT p.id,
                       r.ma AS role_code,
                       p.ma_phan_he,
                       CASE WHEN p.hieu_luc_tu <= @now AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > @now) THEN 1 ELSE 0 END AS is_active,
                       CASE WHEN p.hieu_luc_den IS NOT NULL AND p.hieu_luc_den <= @now THEN 1 ELSE 0 END AS is_ended,
                       q.ma AS denied_perm_code
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                LEFT JOIN dbo.phan_quyen_nguoi_dung_tu_choi d ON d.grant_id = p.id
                LEFT JOIN dbo.quyen q ON q.id = d.quyen_id
                WHERE p.nguoi_dung_id = ?
                  AND p.ma_phan_he = ?
                  AND p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                ORDER BY p.id, q.ma
                """,
                rs -> {
                    boolean active = rs.getInt("is_active") == 1;
                    boolean ended = rs.getInt("is_ended") == 1;
                    if (ended) {
                        hasEnded[0] = true;
                    }
                    if (!active) {
                        return;
                    }
                    long grantId = rs.getLong("id");
                    String roleCode = rs.getString("role_code");
                    var grant = activeById.computeIfAbsent(
                            grantId, id -> new MutableGrant(id, roleCode, moduleCode, new LinkedHashSet<>()));
                    String deniedPerm = rs.getString("denied_perm_code");
                    if (deniedPerm != null) {
                        grant.denied.add(deniedPerm);
                    }
                },
                userId,
                moduleCode.name());

        var activeGrants = new ArrayList<DirectGrant>(activeById.size());
        for (var grant : activeById.values()) {
            activeGrants.add(new DirectGrant(grant.id, grant.roleCode, grant.moduleCode, grant.denied));
        }
        return new DirectGrantSnapshot(activeGrants, hasEnded[0]);
    }

    /** Reads all active canonical direct grants (la_grant_chuan = 1) across all modules for bootstrap in 1 query. */
    public List<DirectGrant> readAllActiveDirectGrants(long userId) {
        var activeById = new LinkedHashMap<Long, MutableGrant>();
        jdbc.query(
                """
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                SELECT p.id,
                       r.ma AS role_code,
                       p.ma_phan_he,
                       q.ma AS denied_perm_code
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                LEFT JOIN dbo.phan_quyen_nguoi_dung_tu_choi d ON d.grant_id = p.id
                LEFT JOIN dbo.quyen q ON q.id = d.quyen_id
                WHERE p.nguoi_dung_id = ?
                  AND p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                  AND p.hieu_luc_tu <= @now
                  AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > @now)
                ORDER BY p.ma_phan_he, p.id, q.ma
                """,
                rs -> {
                    var module = GrantModuleCode.fromCode(rs.getString("ma_phan_he"));
                    if (module == null) {
                        return;
                    }
                    long grantId = rs.getLong("id");
                    String roleCode = rs.getString("role_code");
                    var grant = activeById.computeIfAbsent(
                            grantId, id -> new MutableGrant(id, roleCode, module, new LinkedHashSet<>()));
                    String deniedPerm = rs.getString("denied_perm_code");
                    if (deniedPerm != null) {
                        grant.denied.add(deniedPerm);
                    }
                },
                userId);

        var result = new ArrayList<DirectGrant>(activeById.size());
        for (var grant : activeById.values()) {
            result.add(new DirectGrant(grant.id, grant.roleCode, grant.moduleCode, grant.denied));
        }
        return List.copyOf(result);
    }

    public boolean hasStaffProfile(long userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.can_bo WHERE nguoi_dung_id = ?", Integer.class, userId);
        return count != null && count > 0;
    }

    private record MutableGrant(long id, String roleCode, GrantModuleCode moduleCode, Set<String> denied) {}
}
