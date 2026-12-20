package pbl6.ctsv.foundation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.foundation.sync.JdbcFoundationSyncReadPort.requireSource;

public final class JdbcStudentReferenceRepository implements StudentReferenceSource {
    private static final String COHORT_FILTER = """
            FROM dbo.khoa_hoc WHERE he_thong_nguon_id = :source AND dang_hien_dien_nguon = 1
            AND (:query = N'' OR CHARINDEX(:query, ma) > 0)
            """;
    private static final String CLASS_FILTER = """
            WHERE l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
            AND (:query = N'' OR CHARINDEX(:query, l.ma) > 0 OR CHARINDEX(:query, l.ten) > 0)
            """;
    // Restrict the read to this term. Without a seek the optimizer timed out searching join orders
    // and scanned every term. A generic FORCESEEK picked the old FK index and did a lookup per row.
    private static final String EFFECTIVE = """
            WITH effective_assignments AS (
                SELECT DISTINCT p.sinh_vien_id, p.lop_ren_luyen_id
                FROM dbo.phan_lop_ren_luyen p WITH (INDEX(ix_sync_read_class_assignments), FORCESEEK)
                WHERE p.hoc_ky_id = :semesterId AND p.dang_hien_dien_nguon = 1
                  AND p.he_thong_nguon_id = :source
                  AND p.lop_ren_luyen_id IN (
                      SELECT l.id FROM dbo.lop_sinh_hoat l
                      WHERE l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1 AND l.lop_ghep_nguon = N'1'
                  )
            )
            """;

    private static final String LOADS = """
            loads AS (
                SELECT sinh_vien_id,
                       CASE WHEN COUNT_BIG(*) > 1 THEN 'MULTIPLE'
                            WHEN MAX(hp_dang_ky) IS NULL THEN 'NULL'
                            WHEN MAX(hp_dang_ky) = 0 THEN 'ZERO'
                            WHEN MAX(hp_dang_ky) < 0 THEN 'NEGATIVE'
                            ELSE 'POSITIVE' END AS academic_status,
                       CASE WHEN COUNT_BIG(*) = 1 THEN MAX(hp_dang_ky) END AS course_load
                FROM dbo.du_lieu_hoc_vu_dong_bo
                WHERE hoc_ky_id = :semesterId AND he_thong_nguon_id = :source AND dang_hien_dien_nguon = 1
                GROUP BY sinh_vien_id
            )
            """;

    private static final String PROFILE = """
            FROM dbo.sinh_vien s
            LEFT JOIN dbo.lop_sinh_hoat l ON l.id = s.lop_hien_tai_id
              AND l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
            LEFT JOIN dbo.khoa_hoc k ON k.id = s.khoa_hoc_hien_tai_id
              AND k.he_thong_nguon_id = :source AND k.dang_hien_dien_nguon = 1
            LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id = s.chuong_trinh_hien_tai_id
              AND c.he_thong_nguon_id = :source AND c.dang_hien_dien_nguon = 1
            LEFT JOIN loads a ON a.sinh_vien_id = s.id
            """;

    private static final String PROFILE_FIELDS = """
            s.id AS student_id, s.mssv, s.ho_ten, l.id AS class_id, k.id AS cohort_id,
            c.loai_ctdt_nguon AS curriculum_type, COALESCE(a.academic_status, 'MISSING') AS academic_status,
            a.course_load
            """;

    private static final String STUDENT_FACTS = "WITH " + LOADS + "SELECT " + PROFILE_FIELDS + """
            , s.nguoi_dung_id, s.dang_hien_dien_nguon AS student_present,
              l.ma AS class_code, l.ten AS class_name,
              k.ma AS cohort_code, k.nam_tuyen_sinh_nguon AS admission_year,
              k.dang_hien_dien_nguon AS cohort_present,
              c.id AS program_id, c.ma AS program_code, c.ten AS program_name
            """ + PROFILE + """
            JOIN OPENJSON(:studentIds) WITH (id bigint '$') i ON i.id = s.id
            WHERE s.he_thong_nguon_id = :source AND s.dang_hien_dien_nguon = 1
            """;

    // Resolve the full semester before narrowing the class or faculty scope.
    private static final String CANDIDATES = EFFECTIVE + ", " + LOADS + """
            , combined AS (
                SELECT sinh_vien_id, COUNT_BIG(*) AS n, MIN(lop_ren_luyen_id) AS combined_id
                FROM effective_assignments GROUP BY sinh_vien_id
            ), resolved AS (
                SELECT
            """ + PROFILE_FIELDS + """
                , CASE WHEN b.n > 1 THEN NULL ELSE COALESCE(b.combined_id, l.id) END AS evaluation_id,
                  CASE WHEN b.n > 1 THEN 'MULTIPLE_COMBINED'
                       WHEN b.combined_id IS NULL AND l.id IS NULL THEN 'NO_TRAINING_CLASS'
                       ELSE 'RESOLVED' END AS placement,
                  CASE WHEN b.n = 1 THEN 1 WHEN b.n IS NULL AND l.id IS NOT NULL THEN 0 END AS is_combined,
                  CASE WHEN mark.id IS NULL THEN 0 ELSE 1 END AS marked
            """ + PROFILE + """
                LEFT JOIN combined b ON b.sinh_vien_id = s.id
                LEFT JOIN OPENJSON(:marked) WITH (id bigint '$') mark ON mark.id = s.id
                WHERE s.he_thong_nguon_id = :source AND s.dang_hien_dien_nguon = 1
                  AND NOT EXISTS (SELECT 1 FROM OPENJSON(:excluded) WITH (id bigint '$') x WHERE x.id = s.id)
                  AND (:allStudents = 1 OR s.id IN (SELECT id FROM OPENJSON(:students) WITH (id bigint '$')))
                  AND (:trainingMode IS NULL OR (l.hinh_thuc_dao_tao_nguon = :trainingMode
                    AND CONVERT(varbinary(1024), l.hinh_thuc_dao_tao_nguon)
                        = CONVERT(varbinary(1024), CAST(:trainingMode AS nvarchar(512)))))
                  AND (:cohort IS NULL OR k.id = :cohort)
                  AND (:curriculum IS NULL
                    OR (:curriculum = N'UNSPECIFIED'
                        AND (c.id IS NULL OR c.loai_ctdt_nguon IS NULL
                            OR CONVERT(varbinary(1024), c.loai_ctdt_nguon)
                                NOT IN (CONVERT(varbinary(1024), N'CN'), CONVERT(varbinary(1024), N'KS'))))
                    OR (:curriculum <> N'UNSPECIFIED' AND c.loai_ctdt_nguon = :curriculum
                        AND CONVERT(varbinary(1024), c.loai_ctdt_nguon)
                            = CONVERT(varbinary(1024), CAST(:curriculum AS nvarchar(512)))))
            ), candidates AS (
                SELECT r.*, u.id AS faculty_id,
                       CASE WHEN r.class_id IS NULL THEN 1 ELSE 0 END AS missing_training,
                       CASE WHEN r.evaluation_id IS NOT NULL AND u.id IS NULL THEN 1 ELSE 0 END AS missing_faculty
                FROM resolved r
                LEFT JOIN dbo.lop_sinh_hoat e ON e.id = r.evaluation_id
                  AND e.he_thong_nguon_id = :source AND e.dang_hien_dien_nguon = 1
                LEFT JOIN dbo.don_vi u ON u.id = e.khoa_quan_ly_id
                  AND u.he_thong_nguon_id = :source AND u.dang_hien_dien_nguon = 1
                  AND (:unitGroup IS NULL OR TRIM(u.ma_bo_phan_nguon) = :unitGroup)
                WHERE (:combined IS NULL OR r.is_combined = :combined)
                  AND (:faculty IS NULL OR u.id = :faculty)
                  AND (:allClasses = 1 OR r.evaluation_id IN (SELECT id FROM OPENJSON(:classes) WITH (id bigint '$')))
                  AND (:eligibleOnly = 0
                       OR r.marked = 1
                       OR (r.academic_status = 'POSITIVE' AND r.placement = 'RESOLVED'
                           AND r.class_id IS NOT NULL AND u.id IS NOT NULL))
            )
            """;

    private static final String NARROW_FIELDS = """
            student_id, evaluation_id, faculty_id, academic_status, placement, missing_training, missing_faculty, marked
            """;

    private static final String CLASS_FACTS = EFFECTIVE + """
            SELECT s.id AS student_id, s.mssv, s.ho_ten, s.nguoi_dung_id,
                   original.id AS training_id, original.ma AS training_code, original.ten AS training_name,
                   ou.id AS training_unit_id, ou.ma AS training_unit_code, ou.ten AS training_unit_name,
                   TRIM(ou.ma_bo_phan_nguon) AS training_unit_group,
                   combined.id AS combined_id, combined.ma AS combined_code, combined.ten AS combined_name,
                   cu.id AS combined_unit_id, cu.ma AS combined_unit_code, cu.ten AS combined_unit_name,
                   TRIM(cu.ma_bo_phan_nguon) AS combined_unit_group
            FROM dbo.sinh_vien s
            LEFT JOIN dbo.lop_sinh_hoat original ON original.id = s.lop_hien_tai_id
              AND original.he_thong_nguon_id = :source AND original.dang_hien_dien_nguon = 1
            LEFT JOIN dbo.don_vi ou ON ou.id = original.khoa_quan_ly_id
              AND ou.he_thong_nguon_id = :source AND ou.dang_hien_dien_nguon = 1
            LEFT JOIN effective_assignments a ON a.sinh_vien_id = s.id
            LEFT JOIN dbo.lop_sinh_hoat combined ON combined.id = a.lop_ren_luyen_id
              AND combined.he_thong_nguon_id = :source AND combined.dang_hien_dien_nguon = 1
            LEFT JOIN dbo.don_vi cu ON cu.id = combined.khoa_quan_ly_id
              AND cu.he_thong_nguon_id = :source AND cu.dang_hien_dien_nguon = 1
            WHERE s.he_thong_nguon_id = :source AND s.dang_hien_dien_nguon = 1
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcStudentReferenceRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public SemesterStatus semesterStatus(VerifiedSourceContext context, long semesterId) {
        return ReferenceQueries.semesterStatus(jdbc, context, semesterId);
    }

    @Override
    public CandidatePage preview(VerifiedSourceContext context, CandidateFilter filter, int page, int size) {
        var params = new HashMap<>(pageParameters(null, page, size, "candidate"));
        var selection = candidateParameters(context, filter);
        if (selection.isEmpty()) {
            return new CandidatePage(List.of(), page, size, 0, Map.of());
        }
        params.putAll(selection);
        var counts = new HashMap<Classification, Long>();
        jdbc.query(CANDIDATES + """
                SELECT academic_status, placement, missing_training, missing_faculty, marked, COUNT_BIG(*) AS total
                FROM candidates GROUP BY academic_status, placement, missing_training, missing_faculty, marked
                """ + aggregateOptions(filter), params, row -> {
            counts.put(classification(row), row.getLong("total"));
        });
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        if (total == 0) {
            return new CandidatePage(List.of(), page, size, 0, counts);
        }
        var items = jdbc.query(CANDIDATES + "SELECT " + NARROW_FIELDS + """
                , mssv, ho_ten, class_id, cohort_id, curriculum_type, course_load
                FROM candidates ORDER BY student_id OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY
                OPTION (RECOMPILE)
                """, params, (row, index) -> new Candidate(selection(row), row.getString("mssv"),
                row.getString("ho_ten"), row.getObject("class_id", Long.class), row.getObject("cohort_id", Long.class),
                row.getString("curriculum_type"), row.getBigDecimal("course_load")));
        return new CandidatePage(items, page, size, total, counts);
    }

    @Override
    public List<Selection> select(VerifiedSourceContext context, CandidateFilter filter) {
        var params = candidateParameters(context, filter);
        if (params.isEmpty()) {
            return List.of();
        }
        String sql = CANDIDATES + "SELECT " + NARROW_FIELDS + " FROM candidates ORDER BY student_id "
                + aggregateOptions(filter);
        return List.copyOf(jdbc.query(sql, params, (row, index) -> selection(row)));
    }

    private static String aggregateOptions(CandidateFilter filter) {
        // For an entire cohort of students, build the class set once instead of a PK seek per assignment.
        boolean wholeTerm = filter.classIds() == null && filter.studentIds() == null && filter.cohortId() == null
                && filter.facultyId() == null && filter.curriculumType() == null;
        return wholeTerm ? "OPTION (RECOMPILE, HASH JOIN)" : "OPTION (RECOMPILE)";
    }

    private Map<String, Object> candidateParameters(VerifiedSourceContext context, CandidateFilter filter) {
        long source = requireSource(context, "units", "classes", "plans", "students", "programs", "cohorts",
                "academic-results", "conduct-class-assignments");
        if (filter == null) {
            throw new IllegalArgumentException("Expected a candidate filter");
        }
        if ((filter.classIds() != null && filter.classIds().isEmpty())
                || (filter.studentIds() != null && filter.studentIds().isEmpty())) {
            return Map.of();
        }
        ReferenceQueries.requireSemester(jdbc, context, filter.semesterId());
        var params = new HashMap<String, Object>();
        params.put("source", source);
        params.put("semesterId", filter.semesterId());
        params.put("cohort", filter.cohortId());
        params.put("curriculum", filter.curriculumType());
        params.put("faculty", filter.facultyId());
        params.put("trainingMode", filter.criteria().trainingMode());
        params.put("unitGroup", filter.criteria().managingUnitGroup());
        params.put("combined", filter.criteria().combined());
        params.put("eligibleOnly", filter.criteria().eligibleOnly());
        params.put("allStudents", filter.studentIds() == null);
        params.put("students", filter.studentIds() == null ? "[]" : ReferenceQueries.ids(filter.studentIds()));
        params.put("allClasses", filter.classIds() == null);
        params.put("classes", filter.classIds() == null ? "[]" : ReferenceQueries.ids(filter.classIds()));
        params.put("marked", ReferenceQueries.ids(filter.markedStudentIds()));
        params.put("excluded", ReferenceQueries.ids(filter.excludedStudentIds()));
        return params;
    }

    private static Selection selection(ResultSet row) throws SQLException {
        return new Selection(row.getLong("student_id"), row.getObject("evaluation_id", Long.class),
                row.getObject("faculty_id", Long.class), classification(row));
    }

    private static Classification classification(ResultSet row) throws SQLException {
        return new Classification(AcademicLoadStatus.valueOf(row.getString("academic_status")),
                ClassStatus.valueOf(row.getString("placement")), row.getBoolean("missing_training"),
                row.getBoolean("missing_faculty"),
                row.getBoolean("marked"));
    }

    @Override
    public Map<Long, StudentIdentity> studentIdentities(Set<Long> ids) {
        return identities(ids, "SELECT s.id, s.mssv, s.ho_ten, s.lop_hien_tai_id FROM dbo.sinh_vien s",
                (row, index) -> new StudentIdentity(row.getLong(1), row.getString(2), row.getString(3),
                        row.getObject(4, Long.class)));
    }

    @Override
    public Map<Long, TrainingClass> classIdentities(Set<Long> ids) {
        return identities(ids, "SELECT s.id, s.ma, s.ten FROM dbo.lop_sinh_hoat s",
                (row, index) -> new TrainingClass(row.getLong(1), row.getString(2), row.getString(3)));
    }

    @Override
    public Map<Long, ManagingUnit> unitIdentities(Set<Long> ids) {
        return identities(ids, "SELECT s.id, s.ma, s.ten FROM dbo.don_vi s",
                (row, index) -> new ManagingUnit(row.getLong(1), row.getString(2), row.getString(3)));
    }

    @Override
    public Map<Long, SemesterIdentity> semesterIdentities(Set<Long> ids) {
        return identities(ids, "SELECT s.id, s.ma, s.ten FROM dbo.hoc_ky s",
                (row, index) -> new SemesterIdentity(row.getLong(1), row.getString(2), row.getString(3)));
    }

    private <T> Map<Long, T> identities(Set<Long> ids, String query, RowMapper<T> mapper) {
        ReferenceQueries.requireTransaction();
        String scope = ReferenceQueries.ids(ids);
        if (ids.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<Long, T>();
        jdbc.query(query + " JOIN OPENJSON(:ids) WITH (id bigint '$') i ON i.id = s.id",
                Map.of("ids", scope), row -> {
                    result.put(row.getLong(1), mapper.mapRow(row, row.getRow()));
                });
        return Map.copyOf(result);
    }

    @Override
    public AcademicSemesterSource.Page findSemesters(VerifiedSourceContext context, String query, int page, int size) {
        var params = new HashMap<>(pageParameters(query, page, size, "semester"));
        params.put("source", requireSource(context, "plans"));
        String filter = """
                FROM dbo.hoc_ky WHERE he_thong_nguon_id = :source AND dang_hien_dien_nguon = 1
                AND (:query = N'' OR CHARINDEX(:query, ma) > 0 OR CHARINDEX(:query, ten) > 0)
                """;
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + filter, params, Long.class);
        var items = jdbc.query("""
                SELECT id, ma, ten, nam_hoc_nguon, ngay_bat_dau, ngay_ket_thuc, trang_thai_xac_minh_moc,
                       dang_hien_dien_nguon, phien_ban
                """ + filter + "ORDER BY ma, id OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY",
                params, (row, index) -> new AcademicSemesterSource.Semester(row.getLong(1), row.getString(2),
                        row.getString(3), row.getString(4), row.getObject(5, LocalDate.class),
                        row.getObject(6, LocalDate.class), row.getString(7), row.getBoolean(8), row.getBytes(9)));
        return new AcademicSemesterSource.Page(items, page, size, total);
    }

    @Override
    public CohortPage findCohorts(VerifiedSourceContext context, String query, int page, int size) {
        var params = new HashMap<>(pageParameters(query, page, size, "cohort"));
        params.put("source", requireSource(context, "cohorts"));
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + COHORT_FILTER, params, Long.class);
        var items = jdbc.query("""
                SELECT id AS cohort_id, ma AS cohort_code, nam_tuyen_sinh_nguon AS admission_year,
                       dang_hien_dien_nguon AS cohort_present
                """ + COHORT_FILTER + " ORDER BY ma, id OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY",
                params, (row, index) -> cohort(row));
        return new CohortPage(items, page, size, total);
    }

    @Override
    public ClassPage findClasses(VerifiedSourceContext context, String query, int page, int size) {
        var params = new HashMap<>(pageParameters(query, page, size, "class"));
        params.put("source", requireSource(context, "classes", "units"));
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.lop_sinh_hoat l\n" + CLASS_FILTER,
                params, Long.class);
        var items = jdbc.query("""
                SELECT l.id, l.ma, l.ten, l.dang_hien_dien_nguon, l.lop_ghep_nguon,
                       u.id AS unit_id, u.ma AS unit_code, u.ten AS unit_name, TRIM(u.ma_bo_phan_nguon) AS unit_group
                FROM dbo.lop_sinh_hoat l
                LEFT JOIN dbo.don_vi u ON u.id = l.khoa_quan_ly_id
                  AND u.he_thong_nguon_id = :source AND u.dang_hien_dien_nguon = 1
                """ + CLASS_FILTER + "ORDER BY l.ma, l.id OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY",
                params, (row, index) -> classSummary(row));
        return new ClassPage(items, page, size, total);
    }

    @Override
    public List<ManagingUnit> findManagingUnitsForClasses(VerifiedSourceContext context, List<Long> classIds) {
        long source = requireSource(context, "classes", "units");
        String scope = ReferenceQueries.ids(classIds);
        if (classIds.isEmpty()) {
            return List.of();
        }
        var units = jdbc.query("""
                SELECT u.id AS unit_id, u.ma AS unit_code, u.ten AS unit_name, TRIM(u.ma_bo_phan_nguon) AS unit_group
                FROM dbo.don_vi u
                WHERE u.he_thong_nguon_id = :source AND u.dang_hien_dien_nguon = 1 AND u.id IN (
                    SELECT l.khoa_quan_ly_id
                    FROM OPENJSON(:scopeJson) WITH (class_id bigint '$') AS scoped_class
                    JOIN dbo.lop_sinh_hoat l ON l.id = scoped_class.class_id
                    WHERE l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
                )
                ORDER BY u.ma, u.id
                """, Map.of("source", source, "scopeJson", scope), (row, index) -> managingUnit(row, ""));
        return List.copyOf(units);
    }

    @Override
    public Map<Long, Student> findStudents(VerifiedSourceContext context, long semesterId, List<Long> studentIds) {
        StudentReferenceSource.validateStudentIds(studentIds);
        long source = requireSource(context, "students", "classes", "cohorts", "programs", "academic-results");
        ReferenceQueries.requirePositive(semesterId);
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        ReferenceQueries.requireSemester(jdbc, context, semesterId);
        var params = Map.of("source", source, "semesterId", semesterId, "studentIds", ReferenceQueries.ids(studentIds));
        var results = new HashMap<Long, Student>();
        for (Student student : jdbc.query(STUDENT_FACTS, params, (row, index) -> student(row))) {
            results.put(student.id(), student);
        }
        return Map.copyOf(results);
    }

    @Override
    public List<StudentClassFacts> findClassFacts(VerifiedSourceContext context, long semesterId, List<Long> studentIds) {
        StudentReferenceSource.validateStudentIds(studentIds);
        long source = requireSource(context, "classes", "students", "units", "conduct-class-assignments");
        ReferenceQueries.requirePositive(semesterId);
        if (studentIds.isEmpty()) {
            return List.of();
        }
        ReferenceQueries.requireSemester(jdbc, context, semesterId);
        return queryClassFacts("AND s.id IN (SELECT id FROM OPENJSON(:studentIds) WITH (id bigint '$'))",
                Map.of("source", source, "semesterId", semesterId, "studentIds", ReferenceQueries.ids(studentIds)));
    }

    @Override
    public List<StudentClassFacts> findClassRosterCandidates(VerifiedSourceContext context, long semesterId, long classId) {
        ReferenceQueries.requirePositive(classId);
        long source = requireSource(context, "classes", "students", "units", "conduct-class-assignments");
        ReferenceQueries.requireSemester(jdbc, context, semesterId);
        return queryClassFacts("""
                AND (original.id = :classId
                   OR EXISTS (SELECT 1 FROM effective_assignments candidate
                              WHERE candidate.sinh_vien_id = s.id AND candidate.lop_ren_luyen_id = :classId))
                """, Map.of("source", source, "semesterId", semesterId, "classId", classId));
    }

    @Override
    public Map<Long, List<Long>> findAssignedClassLeaders(
            VerifiedSourceContext context, long semesterId, Set<Long> classIds) {
        long source = requireSource(context, "classes", "students", "class-officers", "plans");
        ReferenceQueries.requirePositive(semesterId);
        String ids = ReferenceQueries.ids(classIds);
        if (classIds.isEmpty()) {
            return Map.of();
        }
        ReferenceQueries.requireSemester(jdbc, context, semesterId);
        var rows = jdbc.query("""
                SELECT DISTINCT p.lop_id, p.sinh_vien_id
                FROM dbo.phan_cong_lop p WITH (INDEX(ix_sync_read_class_officers), FORCESEEK)
                JOIN OPENJSON(:ids) WITH (id bigint '$') requested ON requested.id = p.lop_id
                JOIN dbo.lop_sinh_hoat l ON l.id = p.lop_id
                  AND l.he_thong_nguon_id = :source AND l.dang_hien_dien_nguon = 1
                JOIN dbo.sinh_vien s ON s.id = p.sinh_vien_id
                  AND s.he_thong_nguon_id = :source AND s.dang_hien_dien_nguon = 1
                WHERE p.he_thong_nguon_id = :source AND p.dang_hien_dien_nguon = 1
                  AND p.hoc_ky_id = :semester AND p.ma_chuc_vu_nguon = N'LT'
                  AND CONVERT(varbinary(128), p.ma_chuc_vu_nguon) = CONVERT(varbinary(128), N'LT')
                ORDER BY p.lop_id, p.sinh_vien_id
                OPTION (RECOMPILE)
                """, Map.of("source", source, "semester", semesterId, "ids", ids),
                (row, index) -> Map.entry(row.getLong(1), row.getLong(2)));
        return Map.copyOf(rows.stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableList()))));
    }

    private List<StudentClassFacts> queryClassFacts(String scope, Map<String, ?> params) {
        var rows = jdbc.query(CLASS_FACTS + scope + "\nORDER BY s.id, combined.id", params,
                (row, index) -> new StudentClassRow(row.getLong("student_id"), row.getString("mssv"),
                        row.getString("ho_ten"), row.getObject("nguoi_dung_id", Long.class),
                        classReference(row, "training_"), classReference(row, "combined_")));
        var byStudent = rows.stream().collect(Collectors.groupingBy(
                StudentClassRow::studentId, LinkedHashMap::new, Collectors.toList()));
        return byStudent.values().stream().map(group -> {
            var student = group.getFirst();
            var combinedClasses = group.stream().map(StudentClassRow::combinedClass).filter(Objects::nonNull).toList();
            return new StudentClassFacts(student.studentId(), student.mssv(), student.fullName(), student.userId(),
                    student.trainingClass(), combinedClasses);
        }).toList();
    }

    private record StudentClassRow(long studentId, String mssv, String fullName, Long userId,
                                   ClassReference trainingClass, ClassReference combinedClass) {}

    private static ClassReference classReference(ResultSet row, String prefix) throws SQLException {
        Long id = row.getObject(prefix + "id", Long.class);
        return id == null ? null : new ClassReference(id, row.getString(prefix + "code"),
                row.getString(prefix + "name"), managingUnit(row, prefix));
    }

    private static Student student(ResultSet row) throws SQLException {
        Long classId = row.getObject("class_id", Long.class);
        var trainingClass = classId == null ? null
                : new TrainingClass(classId, row.getString("class_code"), row.getString("class_name"));
        Long programId = row.getObject("program_id", Long.class);
        var program = programId == null ? null : new Program(programId, row.getString("program_code"),
                row.getString("program_name"), row.getString("curriculum_type"));
        var status = AcademicLoadStatus.valueOf(row.getString("academic_status"));
        return new Student(row.getLong("student_id"), row.getString("mssv"), row.getString("ho_ten"),
                row.getObject("nguoi_dung_id", Long.class),
                row.getBoolean("student_present"),
                trainingClass, cohort(row), program,
                new AcademicLoad(status, row.getBigDecimal("course_load")));
    }

    private static Cohort cohort(ResultSet row) throws SQLException {
        Long id = row.getObject("cohort_id", Long.class);
        return id == null ? null : new Cohort(id, row.getString("cohort_code"),
                row.getString("admission_year"), row.getBoolean("cohort_present"));
    }

    private static ClassSummary classSummary(ResultSet row) throws SQLException {
        return new ClassSummary(row.getLong("id"), row.getString("ma"), row.getString("ten"),
                row.getBoolean("dang_hien_dien_nguon"), managingUnit(row, ""), row.getString("lop_ghep_nguon"));
    }

    private static ManagingUnit managingUnit(ResultSet row, String prefix) throws SQLException {
        Long unitId = row.getObject(prefix + "unit_id", Long.class);
        return unitId == null ? null
                : new ManagingUnit(unitId, row.getString(prefix + "unit_code"), row.getString(prefix + "unit_name"),
                        row.getString(prefix + "unit_group"));
    }

    private static Map<String, Object> pageParameters(String query, int page, int size, String catalog) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid " + catalog + " page");
        }
        return Map.of("query", query == null ? "" : query.strip(), "offset", (long) page * size, "size", size);
    }
}
