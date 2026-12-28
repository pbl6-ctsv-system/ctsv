package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.*;
import static pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition.TRUONG_KHOA;

/** Current source position and eligibility. This reader never grants permissions. */
public class ShcnFacultyHeadSource {
    public record Head(long unitId, String code, String name) {
    }

    private record Candidate(long id, long unit) {
    }

    private final JdbcTemplate jdbc;
    private final FoundationSyncReadPort snapshots;
    private final StaffReferenceSource staff;
    private final String sourceCode;

    public ShcnFacultyHeadSource(JdbcTemplate jdbc, FoundationSyncReadPort snapshots,
            StaffReferenceSource staff, String sourceCode) {
        this.jdbc = jdbc;
        this.snapshots = snapshots;
        this.staff = staff;
        this.sourceCode = sourceCode;
    }

    public List<Head> resolve(long user) {
        try {
            return find(user);
        } catch (FoundationSyncReadPort.ReadUnavailable e) {
            throw new ShcnParticipantRolePort.Failure();
        }
    }

    private List<Head> find(long user) {
        var source = snapshots.acquireVerifiedSnapshotGate(Set.of("staff", "units"));
        if (sourceCode == null || sourceCode.isBlank())
            throw new ShcnParticipantRolePort.Failure();
        var candidates = jdbc.query(
                """
   SELECT c.id,c.don_vi_nguon_id FROM dbo.can_bo c WITH(HOLDLOCK)
   JOIN dbo.he_thong_ngoai h WITH(HOLDLOCK) ON h.id=c.he_thong_nguon_id AND h.ma=?
   WHERE c.he_thong_nguon_id=? AND c.nguoi_dung_id=? AND c.dang_hien_dien_nguon=1 AND c.don_vi_nguon_id IS NOT NULL
   """,
                (r, n) -> new Candidate(r.getLong(1), r.getLong(2)), sourceCode, source.sourceId(), user);
        if (candidates.size() > 1)
            throw new ShcnParticipantRolePort.Failure();
        if (candidates.isEmpty())
            return List.of();
        var candidate = candidates.getFirst();
        var serving = staff.findServingStaff(source, Set.of(candidate.unit()), Set.of(TRUONG_KHOA));
        if (serving.size() > 1)
            throw new ShcnParticipantRolePort.Failure();
        if (serving.isEmpty())
            return List.of();
        var person = serving.getFirst();
        if (person.id() != candidate.id() || !Objects.equals(person.userId(), user) || !person.present()
                || person.position() != TRUONG_KHOA
                || !Objects.equals(person.employingUnitId(), candidate.unit())
                || !"199".equals(person.unitGroupCode()))
            return List.of();
        return List.copyOf(jdbc.query("""
   SELECT id,ma,ten FROM dbo.don_vi WITH(HOLDLOCK)
   WHERE id=? AND he_thong_nguon_id=? AND dang_hien_dien_nguon=1 AND TRIM(ma_bo_phan_nguon)=N'199'
   """, (r, n) -> new Head(r.getLong(1), r.getString(2), r.getString(3)), candidate.unit(),
                source.sourceId()));
    }
}
