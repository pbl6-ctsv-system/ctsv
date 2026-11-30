package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAccess.Failure;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;

/** Programme catalogue plus a separately selected roster for current scholarship flows.
 * Semester codes YY10/YY20/YY21 define programme chronology, never FK order.
 * Legacy catalog methods retain their historical student admission semantics for compatibility.
 * Native read locks last until the caller commits; programmeRoster covers selected ranges only.
 */
public final class ScholarshipScopeRepository implements ScholarshipScopeSource {
    private final JdbcTemplate jdbc;
    private final AcademicSemesterSource semesters;
    private final ObjectMapper json;
    public ScholarshipScopeRepository(JdbcTemplate jdbc,AcademicSemesterSource semesters,ObjectMapper json) {
        this.jdbc=jdbc;this.semesters=semesters;this.json=json;
    }
    @Override public Catalog catalog(long sourceSemesterId) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Scope source requires a local transaction");
        var semester=semesters.findById(sourceSemesterId).orElseThrow(()->new Failure(404,"NOT_FOUND","sourceSemesterId"));
        if(!semester.present()||!semesterCode(semester.code())) throw unavailable();
        var rows=jdbc.query("""
            SELECT s.id,s.dang_hien_dien_nguon,s.khoa_hoc_hien_tai_id,s.chuong_trinh_hien_tai_id,
                k.id AS cohort_id,k.ma AS cohort_code,k.dang_hien_dien_nguon AS cohort_present,
                c.id AS program_id,c.nganh_noi_bo_id,c.dang_hien_dien_nguon AS program_present,
                n.id AS major_id,n.ma AS major_code,n.ten AS major_name,n.dang_hien_dien_nguon AS major_present,
                s.hoc_ky_bat_dau_nguon_id,h.ma AS first_semester_code,h.dang_hien_dien_nguon AS first_semester_present
            FROM dbo.sinh_vien s WITH(HOLDLOCK)
            LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=s.khoa_hoc_hien_tai_id
            LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=s.chuong_trinh_hien_tai_id
            LEFT JOIN dbo.nganh_noi_bo n WITH(HOLDLOCK) ON n.id=c.nganh_noi_bo_id
            LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=s.hoc_ky_bat_dau_nguon_id
            ORDER BY s.id
            """,(row,index)-> {
                var values=new ArrayList<Object>();
                for(int column=1;column<=17;column++) values.add(row.getObject(column));
                return values;
            });
        // Full rows and term identity are hashed, never a filtered page, count alone or MAX(rowversion).
        final String revision;
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update("foundation:fixed-student-cohort-major:v1|".getBytes(StandardCharsets.UTF_8));
            digest.update(json.writeValueAsBytes(List.of(sourceSemesterId,semester.code()==null?"":semester.code(),
                semester.version()==null?new byte[0]:semester.version())));
            revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(rows)));
        } catch(Exception e) {throw new IllegalStateException("Cannot fingerprint scope source",e);}
        record Pair(long cohort,long major) {}
        var groups=new LinkedHashMap<Pair,Group>();
        for(var row:rows) {
            if(!Boolean.TRUE.equals(row.get(1))) continue;
            if(row.get(14)==null||!semesterCode((String)row.get(15))||!Boolean.TRUE.equals(row.get(16))) throw unavailable();
            if(((String)row.get(15)).compareTo(semester.code())>0) continue;
            if(row.get(4)==null||row.get(7)==null||row.get(10)==null||!Boolean.TRUE.equals(row.get(6))
                    ||!Boolean.TRUE.equals(row.get(9))||!Boolean.TRUE.equals(row.get(13))) throw unavailable();
            long cohort=((Number)row.get(4)).longValue(),major=((Number)row.get(10)).longValue();
            var key=new Pair(cohort,major);var previous=groups.get(key);
            int count=previous==null?1:Math.addExact(previous.studentCount(),1);
            groups.put(key,new Group(cohort,(String)row.get(5),major,(String)row.get(11),(String)row.get(12),count));
        }
        return new Catalog(revision,groups.values().stream().sorted(Comparator.comparingLong(Group::cohortId).thenComparingLong(Group::majorId)).toList());
    }

    @Override public CatalogV2 catalogV2(long sourceSemesterId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Scope source requires a local transaction");
        }
        var semester = semesters.findById(sourceSemesterId)
            .orElseThrow(() -> new Failure(404, "NOT_FOUND", "sourceSemesterId"));
        if (!semester.present() || !semesterCode(semester.code())) throw unavailable();

        // LEFT JOIN preserves missing mappings for validation. HOLDLOCK also protects absent
        // rows and the roster range, rather than only the students already counted in a group.
        var rows = jdbc.query("""
            SELECT s.id AS student_id,s.dang_hien_dien_nguon AS student_present,
                k.id AS cohort_id,k.ma AS cohort_code,k.dang_hien_dien_nguon AS cohort_present,
                c.id AS program_id,c.ma AS program_code,c.ten AS program_name,
                c.loai_ctdt_nguon AS program_type,c.dang_hien_dien_nguon AS program_present,
                n.id AS national_major_id,n.ma AS national_major_code,n.ten AS national_major_name,
                n.dang_hien_dien_nguon AS national_major_present,
                s.hoc_ky_bat_dau_nguon_id AS first_semester_id,
                h.ma AS first_semester_code,h.dang_hien_dien_nguon AS first_semester_present
            FROM dbo.sinh_vien s WITH(HOLDLOCK)
            LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=s.khoa_hoc_hien_tai_id
            LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=s.chuong_trinh_hien_tai_id
            LEFT JOIN dbo.nganh_quoc_gia n WITH(HOLDLOCK) ON n.id=c.nganh_quoc_gia_id
            LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=s.hoc_ky_bat_dau_nguon_id
            ORDER BY s.id
            """, (row, index) -> new ScopeRow(
                row.getLong("student_id"), row.getBoolean("student_present"),
                row.getObject("cohort_id", Long.class), row.getString("cohort_code"), row.getObject("cohort_present", Boolean.class),
                row.getObject("program_id", Long.class), row.getString("program_code"), row.getString("program_name"),
                row.getString("program_type"), row.getObject("program_present", Boolean.class),
                row.getObject("national_major_id", Long.class), row.getString("national_major_code"), row.getString("national_major_name"),
                row.getObject("national_major_present", Boolean.class), row.getObject("first_semester_id", Long.class),
                row.getString("first_semester_code"), row.getObject("first_semester_present", Boolean.class)));

        record GroupKey(long cohortId, long nationalMajorId, long programId) {}
        var groups = new HashMap<GroupKey, GroupV2>();
        for (var row : rows) {
            if (!row.studentPresent()) continue;
            if (row.firstSemesterId() == null || !semesterCode(row.firstSemesterCode())
                    || !Boolean.TRUE.equals(row.firstSemesterPresent())) throw unavailable();
            // Future admissions do not need cohort/program mappings for an earlier assessment.
            if (row.firstSemesterCode().compareTo(semester.code()) > 0) continue;
            if (row.cohortId() == null || row.programId() == null || row.nationalMajorId() == null
                    || !Boolean.TRUE.equals(row.cohortPresent()) || !Boolean.TRUE.equals(row.programPresent())
                    || !Boolean.TRUE.equals(row.nationalMajorPresent())) throw unavailable();
            var key = new GroupKey(row.cohortId(), row.nationalMajorId(), row.programId());
            var previous = groups.get(key);
            int count = previous == null ? 1 : Math.addExact(previous.studentCount(), 1);
            groups.put(key, new GroupV2(row.cohortId(), row.cohortCode(), row.nationalMajorId(),
                row.nationalMajorCode(), row.nationalMajorName(), row.programId(), row.programCode(),
                row.programName(), programType(row.programType()), count));
        }
        var ordered = groups.values().stream().sorted(Comparator.comparingLong(GroupV2::cohortId)
            .thenComparingLong(GroupV2::nationalMajorId).thenComparingLong(GroupV2::programId)).toList();
        return new CatalogV2(revisionV2(sourceSemesterId, semester, rows), ordered);
    }

    @Override public ProgramCatalog programCatalog(long sourceSemesterId) {
        var semester=programmeSemester(sourceSemesterId);
        var programs=jdbc.query("""
            SELECT c.id,c.ma,c.ten,c.loai_ctdt_nguon,c.nganh_quoc_gia_id,
                n.ma AS major_code,n.ten AS major_name,c.hoc_ky_bat_dau_id,h.ma AS start_code
            FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK)
            JOIN dbo.nganh_quoc_gia n WITH(HOLDLOCK) ON n.id=c.nganh_quoc_gia_id
            JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
            WHERE c.dang_hien_dien_nguon=1 AND n.dang_hien_dien_nguon=1 AND h.dang_hien_dien_nguon=1
            ORDER BY c.id
            """,(row,index)->new Program(row.getLong("nganh_quoc_gia_id"),row.getString("major_code"),row.getString("major_name"),
                row.getLong("id"),row.getString("ma"),row.getString("ten"),programType(row.getString("loai_ctdt_nguon")),
                row.getLong("hoc_ky_bat_dau_id"),row.getString("start_code"))).stream()
            .filter(p->semesterCode(p.startSemesterCode())&&p.startSemesterCode().compareTo(semester.code())<=0).toList();
        return new ProgramCatalog(fingerprint("foundation:programme-catalog:v3",sourceSemesterId,semester,programs),programs);
    }

    @Override public ProgramRoster programRoster(long sourceSemesterId,List<Long> programIds) {
        var semester=programmeSemester(sourceSemesterId);
        var ids=programIds.stream().distinct().sorted().toList();
        if(ids.isEmpty()||ids.size()>2000||ids.stream().anyMatch(id->id<1)) throw new IllegalArgumentException("Invalid selected programmes");
        record Student(long id,long programId,boolean present) {}
        // At most 2000 parameters (SQL Server limit2100). The predicate/locks cover selected
        // programme ranges including absent rows/phantoms, not a global student fingerprint.
        var rows=jdbc.query("""
            SELECT s.id,s.chuong_trinh_hien_tai_id,s.dang_hien_dien_nguon
            FROM dbo.sinh_vien s WITH(HOLDLOCK,INDEX(ix_sinh_vien_chuong_trinh_hien_tai_id),FORCESEEK)
            WHERE s.chuong_trinh_hien_tai_id IN (%s)
            ORDER BY s.id
            """.formatted(String.join(",",Collections.nCopies(ids.size(),"?"))),
            (row,index)->new Student(row.getLong(1),row.getLong(2),row.getBoolean(3)),ids.toArray());
        var counts=new HashMap<Long,Integer>();ids.forEach(id->counts.put(id,0));
        for(var row:rows) if(row.present()) counts.compute(row.programId(),(id,count)->Math.addExact(count,1));
        return new ProgramRoster(fingerprint("foundation:programme-roster:v3",sourceSemesterId,semester,List.of(ids,rows)),
            ids.stream().map(id->new ProgramCount(id,counts.get(id))).toList());
    }
    private AcademicSemesterSource.Semester programmeSemester(long sourceSemesterId) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Scope source requires a local transaction");
        var semester=semesters.findById(sourceSemesterId).orElseThrow(()->new Failure(404,"NOT_FOUND","sourceSemesterId"));
        if(!semester.present()||!semesterCode(semester.code())) throw unavailable();
        return semester;
    }
    private String fingerprint(String namespace,long id,AcademicSemesterSource.Semester semester,Object rows) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");digest.update((namespace+"|").getBytes(StandardCharsets.UTF_8));
            digest.update(json.writeValueAsBytes(List.of(id,semester.code(),semester.version()==null?new byte[0]:semester.version())));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(rows)));
        } catch(Exception failure) {throw new IllegalStateException("Cannot fingerprint programme source",failure);}
    }

    private String revisionV2(long sourceSemesterId, AcademicSemesterSource.Semester semester, List<ScopeRow> rows) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update("foundation:fixed-student-cohort-national-major-program:v2|".getBytes(StandardCharsets.UTF_8));
            digest.update(json.writeValueAsBytes(List.of(sourceSemesterId, semester.code(),
                semester.version() == null ? new byte[0] : semester.version())));
            // Raw type and the entire ordered roster are included even for absent/future students.
            // No grade/status filter, page/filter hash, aggregate count or MAX(rowversion) substitute.
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(rows)));
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot fingerprint scope source", failure);
        }
    }

    private static String programType(String raw) {
        return "CN".equals(raw) || "KS".equals(raw) ? raw : null;
    }

    private record ScopeRow(long studentId, boolean studentPresent,
        Long cohortId, String cohortCode, Boolean cohortPresent,
        Long programId, String programCode, String programName, String programType, Boolean programPresent,
        Long nationalMajorId, String nationalMajorCode, String nationalMajorName, Boolean nationalMajorPresent,
        Long firstSemesterId, String firstSemesterCode, Boolean firstSemesterPresent) {}

    private static boolean semesterCode(String code) {return code!=null&&code.matches("[0-9]{2}(10|20|21)");}
    private static Failure unavailable() {return new Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");}
}
