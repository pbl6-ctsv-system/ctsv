package pbl6.ctsv.foundation.sync;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import javax.sql.DataSource;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.repository.JdbcStaffReferenceRepository;
import pbl6.ctsv.foundation.repository.JdbcStudentReferenceRepository;

import static org.assertj.core.api.Assertions.assertThat;

class FoundationReadExecutionPlanIT {
    private static final Map<String, String> INDEXES = Map.of(
            "ix_sync_read_staff", "can_bo",
            "ix_sync_read_class_officers", "phan_cong_lop",
            "ix_sync_read_class_advisors", "phan_cong_co_van_lop",
            "ix_sync_read_students", "sinh_vien",
            "ix_sync_read_class_assignments", "phan_lop_ren_luyen",
            "ix_sync_read_academic_results", "du_lieu_hoc_vu_dong_bo");

    private static final Set<String> RESOURCES = Set.of("classes", "students", "plans", "cohorts", "programs",
            "academic-results", "conduct-class-assignments", "units", "class-advisors", "class-officers", "staff");

    @ParameterizedTest
    @ValueSource(ints = {5000, 10000})
    void compareActualPlansOfTheSamePortCalls(int size) throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new PlanJdbc(ds, size);
        var fixture = SyncReadFixture.create(jdbc, RESOURCES);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var ctx = fixture.port(jdbc).acquireVerifiedSnapshotGate(RESOURCES);
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                SyncTargetTestDatabase.guard(connection);
                assertThat(connection.getAutoCommit()).isFalse();
                return null;
            });
            seed(jdbc, fixture.sourceId(), size);
            // All rows were inserted in this transaction, so auto-stats may still reflect empty tables.
            for (var table : List.of("du_lieu_hoc_vu_dong_bo", "phan_lop_ren_luyen", "sinh_vien", "can_bo",
                    "phan_cong_co_van_lop", "phan_cong_lop", "lop_sinh_hoat", "don_vi")) {
                jdbc.execute("UPDATE STATISTICS dbo." + table + " WITH FULLSCAN");
            }
            var ids = jdbc.queryForList("SELECT id FROM dbo.sinh_vien WHERE he_thong_nguon_id=? ORDER BY id",
                    Long.class, ctx.sourceId());
            assertThat(ids).hasSize(size);
            var classes = jdbc.queryForList("SELECT id FROM dbo.lop_sinh_hoat WHERE he_thong_nguon_id=?",
                    Long.class, ctx.sourceId());
            long faculty = jdbc.queryForObject("SELECT MIN(id) FROM dbo.don_vi WHERE he_thong_nguon_id=?",
                    Long.class, ctx.sourceId());
            long semester = jdbc.queryForObject("SELECT id FROM dbo.hoc_ky WHERE he_thong_nguon_id=? AND ma LIKE 'P6-%'",
                    Long.class, ctx.sourceId());
            var scope = new Scope(ctx, semester, faculty, Set.copyOf(classes), ids);
            measure(jdbc, scope, "B");
            // The six test-only DISABLEs, the fixture and all writes roll back together, even on assertion failure.
            INDEXES.forEach((index, table) -> jdbc.execute("ALTER INDEX " + index + " ON dbo." + table + " DISABLE"));
            measure(jdbc, scope, "A");
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE name LIKE 'ix_sync_read[_]%'"
                + " AND is_disabled=0", Integer.class)).isEqualTo(6);
        assertThat(jdbc.used).containsExactlyInAnyOrderElementsOf(INDEXES.keySet());
    }

    private record Scope(VerifiedSourceContext context, long semester, long faculty, Set<Long> classes, List<Long> ids) {}

    private static void measure(PlanJdbc jdbc, Scope scope, String variant) {
        var students = new JdbcStudentReferenceRepository(jdbc);
        var staff = new JdbcStaffReferenceRepository(jdbc);
        int n = scope.ids.size();
        for (int percent : List.of(0, 50, 99)) {
            int skip = n * percent / 100;
            var excluded = Set.copyOf(scope.ids.subList(0, skip));
            var filter = new CandidateFilter(scope.semester, null, null, null, null, null, Set.of(), excluded);
            assertThat(jdbc.measure(variant + "-select-" + percent,
                    () -> students.select(scope.context, filter).size())).isEqualTo(n - skip);
            if (percent == 0) {
                assertThat(jdbc.measure(variant + "-preview",
                        () -> students.preview(scope.context, filter, 0, 50).items().size())).isEqualTo(50);
            }
        }
        assertThat(jdbc.measure(variant + "-officers", () -> students.findAssignedClassLeaders(
                scope.context, scope.semester, scope.classes).size())).isEqualTo(200);
        var nominees = students.findAssignedClassLeaders(scope.context, scope.semester, scope.classes)
                .values().stream().filter(ids -> ids.size() == 1).map(List::getFirst).distinct().toList();
        assertThat(jdbc.measure(variant + "-nominees", () -> students.findClassFacts(
                scope.context, scope.semester, nominees).size())).isEqualTo(nominees.size());
        assertThat(jdbc.measure(variant + "-advisors", () -> staff.findAssignedHomeroomTeachers(
                scope.context, scope.semester, scope.classes).size())).isEqualTo(scope.classes.size());
        assertThat(jdbc.measure(variant + "-staff", () -> staff.findServingStaff(scope.context, Set.of(scope.faculty),
                Set.of(FacultyPosition.TRUONG_KHOA, FacultyPosition.PHO_TRUONG_KHOA)).size())).isEqualTo(2);
    }

    private static void seed(JdbcTemplate jdbc, long source, int size) {
        jdbc.update("""
                DECLARE @src bigint=?, @p nvarchar(32);
                SET @p = CONCAT('P6-', @src, '-');
                INSERT dbo.hoc_ky(he_thong_nguon_id, ma) VALUES (@src, @p);
                INSERT dbo.khoa_hoc(he_thong_nguon_id, ma) VALUES (@src, @p);
                INSERT dbo.chuong_trinh_dao_tao(he_thong_nguon_id, ma, loai_ctdt_nguon) VALUES (@src, @p, N'CN');

                INSERT dbo.don_vi(he_thong_nguon_id, ma, ten)
                SELECT @src, CONCAT(@p,value), CONCAT(N'Khoa ',value) FROM GENERATE_SERIES(1,40);
                INSERT dbo.lop_sinh_hoat(he_thong_nguon_id, ma, khoa_quan_ly_id, lop_ghep_nguon)
                SELECT @src, CONCAT(@p,g.value), u.id, IIF(g.value > 200, '1', '0')
                FROM GENERATE_SERIES(1,220) g JOIN dbo.don_vi u ON u.ma=CONCAT(@p,1+(g.value-1)%40);
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, don_vi_nguon_id, ma_chuc_vu_nguon)
                SELECT @src, CONCAT(@p,g.value), CONCAT(N'Cán bộ ',g.value), u.id,
                       CASE WHEN g.value<=40 THEN 'CV1209' WHEN g.value<=80 THEN 'CV1210' END
                FROM GENERATE_SERIES(1,2000) g JOIN dbo.don_vi u ON u.ma=CONCAT(@p,1+(g.value-1)%40);
                DECLARE @term bigint = (SELECT id FROM dbo.hoc_ky WHERE he_thong_nguon_id = @src);
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id,hoc_ky_id,lop_id,can_bo_chu_nhiem_id)
                SELECT @src, @term, l.id, c.id FROM dbo.lop_sinh_hoat l JOIN dbo.can_bo c ON c.ma_cb=l.ma
                WHERE l.he_thong_nguon_id=@src;
                """, source);
        jdbc.update("""
                DECLARE @src bigint=?, @n int=?, @p nvarchar(32);
                SET @p = CONCAT('P6-', @src, '-');
                DECLARE @cohort bigint = (SELECT id FROM dbo.khoa_hoc WHERE he_thong_nguon_id = @src);
                DECLARE @program bigint = (SELECT id FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id = @src);
                INSERT dbo.sinh_vien(he_thong_nguon_id, mssv, ho_ten, lop_hien_tai_id, khoa_hoc_hien_tai_id,
                                     chuong_trinh_hien_tai_id)
                SELECT @src, CONCAT(@p,g.value), CONCAT(N'Sinh viên ',g.value), l.id, @cohort,
                       @program
                FROM GENERATE_SERIES(1,@n) g JOIN dbo.lop_sinh_hoat l ON l.ma=CONCAT(@p,1+(g.value-1)%200);
                """, source, size);
        jdbc.update("""
                DECLARE @src bigint=?, @p nvarchar(32);
                SET @p = CONCAT('P6-', @src, '-');
                DECLARE @term bigint = (SELECT id FROM dbo.hoc_ky WHERE he_thong_nguon_id = @src);
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,hoc_ky_id,sinh_vien_id,hp_dang_ky)
                SELECT @src, @term, id, CASE id%100 WHEN 2 THEN NULL WHEN 3 THEN 0 ELSE 7 END
                FROM dbo.sinh_vien WHERE he_thong_nguon_id=@src AND id%100<>0;
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,hoc_ky_id,sinh_vien_id,hp_dang_ky)
                SELECT @src, @term, id, 1 FROM dbo.sinh_vien WHERE he_thong_nguon_id=@src AND id%100=1;
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                              sinh_vien_id,lop_ren_luyen_id)
                SELECT @src,s.mssv,@term,s.id,l.id FROM dbo.sinh_vien s
                JOIN dbo.lop_sinh_hoat l ON l.ma=CONCAT(@p,201+(s.id/5)%20)
                WHERE s.he_thong_nguon_id=@src AND s.id%5=0;

                -- Prior terms of the same student population make the semester predicate selective.
                INSERT dbo.hoc_ky(he_thong_nguon_id, ma)
                SELECT @src, CONCAT('H-', @p, value) FROM GENERATE_SERIES(1,3);
                INSERT dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                         lop_id,sinh_vien_id,ma_chuc_vu_nguon)
                SELECT @src, CONCAT(s.id,'-',h.id), h.id, s.lop_hien_tai_id, s.id, N'LT'
                FROM (SELECT lop_hien_tai_id, MIN(id) AS id FROM dbo.sinh_vien
                      WHERE he_thong_nguon_id=@src GROUP BY lop_hien_tai_id) s
                CROSS JOIN dbo.hoc_ky h WHERE h.he_thong_nguon_id=@src;
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id,hoc_ky_id,lop_id,can_bo_chu_nhiem_id)
                SELECT @src,h.id,l.id,c.id FROM dbo.lop_sinh_hoat l JOIN dbo.can_bo c ON c.ma_cb=l.ma
                CROSS JOIN dbo.hoc_ky h
                WHERE l.he_thong_nguon_id=@src AND h.he_thong_nguon_id=@src AND h.id<>@term;
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                              sinh_vien_id,lop_ren_luyen_id)
                SELECT @src,CONCAT(s.mssv,'-',h.id),h.id,s.id,l.id FROM dbo.sinh_vien s
                JOIN dbo.lop_sinh_hoat l ON l.ma=CONCAT(@p,201+(s.id/5)%20)
                CROSS JOIN dbo.hoc_ky h
                WHERE s.he_thong_nguon_id=@src AND s.id%5=0 AND h.he_thong_nguon_id=@src AND h.id<>@term;
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,hoc_ky_id,sinh_vien_id,hp_dang_ky)
                SELECT @src,h.id,s.id,6 FROM dbo.sinh_vien s CROSS JOIN dbo.hoc_ky h
                WHERE s.he_thong_nguon_id=@src AND h.he_thong_nguon_id=@src AND h.id<>@term;
                """, source);
    }

    /** Collect Spring's actual bound statements, then replay them on the same connection with statistics XML. */
    private static final class PlanJdbc extends JdbcTemplate {
        private final int size;
        private final List<PreparedStatementCreator> calls = new ArrayList<>();
        private final Set<String> used = new HashSet<>();
        private final Path folder = Path.of("target", "sync-06-plans");
        private boolean capture;
        private boolean baseline;

        PlanJdbc(DataSource ds, int size) throws IOException {
            super(ds);
            this.size = size;
            Files.createDirectories(folder);
        }

        @Override
        public <T> T query(PreparedStatementCreator creator, PreparedStatementSetter setter,
                           ResultSetExtractor<T> extractor) {
            if (baseline) {
                creator = withoutV86Hints(creator);
            }
            if (capture) {
                assertThat(setter).isNull();
                calls.add(creator);
            }
            return super.query(creator, setter, extractor);
        }

        // Variant A represents the pre-V86 schema. Drop only the three hints that name unavailable indexes.
        // Use the real bound parameters, transaction, port and row mapping in both variants.
        private static PreparedStatementCreator withoutV86Hints(PreparedStatementCreator original) {
            return connection -> {
                var proxy = new ProxyFactory(connection);
                proxy.addAdvice((MethodInterceptor) invocation -> {
                    if ("prepareStatement".equals(invocation.getMethod().getName())) {
                        var args = invocation.getArguments();
                        args[0] = ((String) args[0])
                                .replace("WITH (INDEX(ix_sync_read_class_assignments), FORCESEEK)", "")
                                .replace("WITH (INDEX(ix_sync_read_class_officers), FORCESEEK)", "")
                                .replace("WITH (INDEX(ix_sync_read_class_advisors), FORCESEEK)", "");
                    }
                    return invocation.proceed();
                });
                return original.createPreparedStatement((Connection) proxy.getProxy());
            };
        }

        int measure(String operation, Supplier<Integer> read) {
            baseline = operation.startsWith("A-");
            calls.clear();
            capture = true;
            long start = System.nanoTime();
            int result = read.get();
            long first = System.nanoTime() - start;
            capture = false;
            assertThat(calls).hasSize(operation.endsWith("preview") ? 3 : operation.endsWith("staff") ? 1 : 2);
            long[] times = new long[20];
            for (int i = 0; i < times.length; i++) {
                start = System.nanoTime();
                int count = read.get();
                times[i] = System.nanoTime() - start;
                assertThat(count).isEqualTo(result);
            }
            Arrays.sort(times);
            long reads = execute((ConnectionCallback<Long>) c -> collectPlans(c, operation));
            System.out.printf(Locale.ROOT,
                    "SYNC06 size=%d op=%s rows=%d queries=%d firstMs=%.2f p50Ms=%.2f p95Ms=%.2f reads=%d%n",
                    size, operation, result, calls.size(), first / 1e6, times[9] / 1e6, times[18] / 1e6, reads);
            return result;
        }

        private long collectPlans(Connection connection, String operation) throws SQLException {
            try (var switcher = connection.createStatement()) {
                switcher.execute("SET STATISTICS XML ON");
                try {
                    long reads = 0;
                    for (int i = 0; i < calls.size(); i++) {
                        String plan = plan(connection, calls.get(i));
                        assertThat(plan.contains("RunTimeCountersPerThread")).as(operation).isTrue();
                        Files.writeString(folder.resolve(size + "-" + operation + "-" + i + ".sqlplan"), plan);
                        reads += inspect(operation, i, plan);
                    }
                    return reads;
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                } finally {
                    switcher.execute("SET STATISTICS XML OFF");
                }
            }
        }

        private long inspect(String operation, int position, String plan) throws IOException {
            try {
                var factory = DocumentBuilderFactory.newDefaultInstance();
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(plan)));
                var scans = document.getElementsByTagName("IndexScan");
                var indexes = new HashSet<String>();
                long lookups = 0;
                long reads = 0;
                for (int i = 0; i < scans.getLength(); i++) {
                    var scan = (Element) scans.item(i);
                    var table = (Element) scan.getElementsByTagName("Object").item(0);
                    var counters = ((Element) scan.getParentNode()).getElementsByTagName("RunTimeCountersPerThread");
                    for (int j = 0; j < counters.getLength(); j++) {
                        var thread = (Element) counters.item(j);
                        if (thread.hasAttribute("ActualLogicalReads")) {
                            reads += Long.parseLong(thread.getAttribute("ActualLogicalReads"));
                        }
                        if ("1".equals(scan.getAttribute("Lookup"))) {
                            lookups += Long.parseLong(thread.getAttribute("ActualExecutions"));
                        }
                        if (Long.parseLong(thread.getAttribute("ActualRows")) > 0) {
                            indexes.add(table.getAttribute("Index").replace("[", "").replace("]", ""));
                        }
                    }
                }
                if (operation.startsWith("A-")) {
                    assertThat(indexes).doesNotContainAnyElementsOf(INDEXES.keySet());
                } else {
                    int maxLookups = 0;
                    assertThat(lookups).as("%s statement %d", operation, position).isLessThanOrEqualTo(maxLookups);
                    indexes.stream().filter(INDEXES::containsKey).forEach(used::add);
                }
                return reads;
            } catch (ParserConfigurationException | SAXException failure) {
                throw new IllegalStateException("Invalid SQL Server execution plan", failure);
            }
        }

        private static String plan(Connection connection, PreparedStatementCreator creator) throws SQLException {
            try (var statement = creator.createPreparedStatement(connection)) {
                boolean result = statement.execute();
                while (result || statement.getUpdateCount() != -1) {
                    if (result) {
                        try (var rows = statement.getResultSet()) {
                            if (rows.getMetaData().getColumnCount() == 1 && rows.next()) {
                                String value = rows.getString(1);
                                if (value != null && value.contains("<ShowPlanXML")) {
                                    return value;
                                }
                            }
                        }
                    }
                    result = statement.getMoreResults();
                }
            }
            throw new AssertionError("Missing actual execution plan");
        }
    }

    @Test
    void upgradesFromV85ToSixCoveringIndexes() throws Exception {
        SyncTargetTestDatabase.resetAndMigrate("85").validate();
        var jdbc = new JdbcTemplate(SyncTargetTestDatabase.dataSource());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE name LIKE 'ix_sync_read[_]%'",
                Integer.class)).isZero();
        SyncTargetTestDatabase.migrateTo("86").validate();
        assertCoveringIndexes();
    }

    @Test
    void migratesWithSixSourceCoveringPresenceIndexes() throws Exception {
        SyncTargetTestDatabase.resetAndMigrate(null).validate();
        assertCoveringIndexes();
    }

    private void assertCoveringIndexes() throws Exception {
        var jdbc = new JdbcTemplate(SyncTargetTestDatabase.dataSource());
        assertThat(jdbc.queryForList("""
                SELECT OBJECT_NAME(i.object_id)
                FROM sys.indexes i
                JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id
                WHERE i.name LIKE N'ix_sync_read[_]%' AND i.has_filter=1
                  AND i.filter_definition LIKE N'%dang_hien_dien_nguon%1%'
                  AND COL_NAME(k.object_id,k.column_id) = 'he_thong_nguon_id'
                  AND k.is_included_column=1
                """, String.class)).containsExactlyInAnyOrder(
                "du_lieu_hoc_vu_dong_bo", "phan_lop_ren_luyen", "sinh_vien", "phan_cong_co_van_lop", "phan_cong_lop", "can_bo");
    }
}
