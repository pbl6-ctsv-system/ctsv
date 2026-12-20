package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.drl.assignment.DrlAssignmentConfiguration;
import pbl6.ctsv.drl.assignment.DrlAssignmentReader;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlReferenceSqlFixture;
import pbl6.ctsv.drl.roster.DrlRosterModels.Command;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.round.DrlRoundReader;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Opt in with -Dtest=DrlRosterScaleBenchmark. Measures service + SQL, excluding HTTP and durable commit. */
@Tag("drl-sql")
class DrlRosterScaleBenchmark extends DrlReferenceSqlFixture {
    private static final int CLASSES = 470;
    private static final int FACULTIES = 9;
    private static final int SEED_BATCH = 1_000;
    private static final String SEED_NUMBERS = """
            WITH digits(n) AS (SELECT n FROM (VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) v(n)),
            numbers(n) AS (
                SELECT 100 * h.n + 10 * t.n + u.n
                FROM digits h CROSS JOIN digits t CROSS JOIN digits u
            )
            """;
    private static final Filter ALL = new Filter(null, null, null, null, null);
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private FoundationSyncReadPort sync;

    @ParameterizedTest
    @ValueSource(ints = {5_000, 10_000, 15_000})
    void measureSchoolRoster(int size) {
        inRollback(() -> {
            long term = semester(key(), true);
            seedSchool(term, size);
            long round = createDraft(term);
            long actor = insert("INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", key());
            jdbc.execute("SET NOCOUNT OFF");
            try (var services = services(actor)) {
                measure(services, actor, round, size);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE id = ?",
                Integer.class, sourceId)).isZero();
    }

    private void measure(AnnotationConfigApplicationContext services, long actor, long round, int size)
            throws IOException {
        var queries = services.getBean(DrlRosterQueries.class);
        var commands = services.getBean(DrlRosterCommands.class);
        var saved = services.getBean(DrlSavedRosterReader.class);
        var assignments = services.getBean(DrlAssignmentReader.class);

        long start = System.nanoTime();
        var page = queries.preview(actor, round, ALL, null, 0, 50);
        long previewMs = elapsed(start);
        assertThat(page.items()).hasSize(50);
        assertThat(page.page().totalElements()).isEqualTo(size);

        start = System.nanoTime();
        var index = queries.compact(actor, round);
        int indexBytes = json.writeValueAsBytes(index).length;
        long compactMs = elapsed(start);
        assertThat(index.groups()).hasSize(CLASSES);
        var ids = index.groups().stream().flatMap(group -> group.studentIds().stream()).map(Long::valueOf).toList();
        assertThat(ids).hasSize(size).doesNotHaveDuplicates();
        var command = new Command(new Selection(Mode.STUDENTS, ALL, List.of(), ids), Map.of(), Map.of());

        start = System.nanoTime();
        var result = commands.add(actor, round, UUID.randomUUID(), command);
        long saveMs = elapsed(start);
        var receipt = json.readTree(result.body());
        assertThat(receipt.required("addedCount").asInt()).isEqualTo(size);
        assertThat(receipt.required("skippedCount").asInt()).isZero();
        assertThat(receipt.required("firstSave").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) " + DrlSavedRosterReader.BALLOT_SCOPE + " WHERE k.DotID = ?",
                Integer.class, round)).isEqualTo(size);

        start = System.nanoTime();
        var summary = saved.summary(actor, round);
        long summaryMs = elapsed(start);
        assertThat(summary.etag()).isNotBlank();
        var groups = json.readValue(summary.body(), DrlRosterIndex.class).groups();
        assertThat(groups).hasSize(CLASSES);
        assertThat(groups.stream().mapToInt(group -> group.ballotIds().size()).sum()).isEqualTo(size);

        start = System.nanoTime();
        var overview = assignments.view(actor, round, null, null);
        long assignmentMs = elapsed(start);
        var view = json.readTree(overview.body());
        assertThat(view.required("ballotCount").asInt()).isEqualTo(size);
        assertThat(view.required("classScopes").size()).isEqualTo(CLASSES);
        assertThat(view.required("facultyScopes").size()).isEqualTo(FACULTIES);
        assertThat(view.path("allowedActions").path(0).asText()).isEqualTo("open");

        String code = "D-" + sourceId + "-" + size;
        start = System.nanoTime();
        var lookup = saved.list(actor, round, ALL, code, true, 0, 15);
        long lookupMs = elapsed(start);
        assertThat(lookup.page().totalElements()).isEqualTo(1);
        assertThat(lookup.items().getFirst().studentCode()).isEqualTo(code);
        System.out.printf("DRL-SCALE synthetic rollback SQL students=%d classes=%d faculties=%d "
                        + "previewMs=%d compactMs=%d compactBytes=%d saveMs=%d summaryMs=%d summaryBytes=%d "
                        + "assignmentsMs=%d assignmentsBytes=%d lookupMs=%d%n",
                size, CLASSES, FACULTIES, previewMs, compactMs, indexBytes, saveMs, summaryMs, summary.body().length,
                assignmentMs, overview.body().length, lookupMs);
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private long createDraft(long term) {
        long form = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(key())).id();
        long round = insert("""
                INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                SELECT ?,?,?,?,DATEADD(hour,1,t),DATEADD(hour,2,t),DATEADD(hour,2,t),DATEADD(hour,3,t)
                FROM (VALUES (SYSDATETIMEOFFSET())) AS now(t)
                """, key(), key(), term, form);
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua(DotID) VALUES (?)", round);
        return round;
    }

    private void seedSchool(long term, int size) {
        long cohort = cohort("2025", "2025", true);
        long program = program("KS", "Kỹ sư", "KS");
        for (int i = 1; i <= FACULTIES; i++) {
            jdbc.update("""
                    INSERT dbo.don_vi(he_thong_nguon_id,ma,ten,ma_bo_phan_nguon,dang_hien_dien_nguon)
                    VALUES (?,?,?,N'199',1)
                    """, sourceId, "K" + i, "Khoa " + i);
        }
        jdbc.update(SEED_NUMBERS + """
                INSERT dbo.lop_sinh_hoat(he_thong_nguon_id,ma,ten,khoa_quan_ly_id,lop_ghep_nguon,
                                         hinh_thuc_dao_tao_nguon,dang_hien_dien_nguon)
                SELECT ?,CONCAT(N'L',a.n+1),CONCAT(N'Lớp ',a.n+1),u.id,N'0',N'HT1',1
                FROM numbers a JOIN dbo.don_vi u ON u.he_thong_nguon_id=? AND u.ma=CONCAT(N'K',a.n%?+1)
                WHERE a.n < ?
                """, sourceId, sourceId, FACULTIES, CLASSES);
        // Bounded batches keep fixture generation independent of SQL Server catalog size and row ordering.
        for (int offset = 0; offset < size; offset += SEED_BATCH) {
            jdbc.update(SEED_NUMBERS + """
                    INSERT dbo.sinh_vien(he_thong_nguon_id,mssv,ho_ten,lop_hien_tai_id,khoa_hoc_hien_tai_id,
                                         chuong_trinh_hien_tai_id,dang_hien_dien_nguon)
                    SELECT ?,CONCAT(N'D-',?,N'-',a.n+?+1),CONCAT(N'Sinh viên ',a.n+?+1),c.id,?,?,1
                    FROM numbers a JOIN dbo.lop_sinh_hoat c
                      ON c.he_thong_nguon_id=? AND c.ma=CONCAT(N'L',(a.n+?)%?+1)
                    WHERE a.n < ?
                    """, sourceId, sourceId, offset, offset, cohort, program, sourceId, offset, CLASSES,
                    Math.min(SEED_BATCH, size - offset));
        }
        jdbc.update("""
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,sinh_vien_id,hoc_ky_id,hp_dang_ky,dang_hien_dien_nguon)
                SELECT ?,id,?,12,1 FROM dbo.sinh_vien WHERE he_thong_nguon_id=?
                """, sourceId, term, sourceId);
        jdbc.update("""
                INSERT dbo.can_bo(he_thong_nguon_id,don_vi_nguon_id,ma_cb,ho_ten,ma_chuc_vu_nguon,huu_tri_nguon)
                SELECT ?,id,CONCAT(N'TK',id),CONCAT(N'Trưởng khoa ',id),N'CV1209',N'0'
                FROM dbo.don_vi WHERE he_thong_nguon_id=?
                UNION ALL
                SELECT ?,khoa_quan_ly_id,CONCAT(N'GV',id),CONCAT(N'Giảng viên ',id),NULL,N'0'
                FROM dbo.lop_sinh_hoat WHERE he_thong_nguon_id=?
                """, sourceId, sourceId, sourceId, sourceId);
        jdbc.update("""
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id,lop_id,hoc_ky_id,can_bo_chu_nhiem_id)
                SELECT ?,l.id,?,cb.id FROM dbo.lop_sinh_hoat l JOIN dbo.can_bo cb
                  ON cb.he_thong_nguon_id=l.he_thong_nguon_id AND cb.ma_cb=CONCAT(N'GV',l.id)
                WHERE l.he_thong_nguon_id=?
                """, sourceId, term, sourceId);
        jdbc.update("""
                INSERT dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,lop_id,
                                         sinh_vien_id,ma_chuc_vu_nguon)
                SELECT ?,CONCAT(N'LT',lop_hien_tai_id),?,lop_hien_tai_id,MIN(id),N'LT'
                FROM dbo.sinh_vien WHERE he_thong_nguon_id=? GROUP BY lop_hien_tai_id
                """, sourceId, term, sourceId);
    }

    private AnnotationConfigApplicationContext services(long actor) {
        var authz = mock(FoundationAuthzPort.class);
        when(authz.checkManagement(actor, DRL, DrlAccess.MANAGE)).thenReturn(AuthorizationDecision.allow());
        var joined = joinFixtureTransaction();
        var context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(context);
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("jdbcTemplate", jdbc);
            factory.registerSingleton("objectMapper", json);
            factory.registerSingleton("transactionManager", joined);
            factory.registerSingleton("foundationAuthzPort", authz);
            factory.registerSingleton("studentReferenceSource", studentReferences);
            factory.registerSingleton("staffReferenceSource", staffReferences);
            factory.registerSingleton("drlReferenceData", references);
            factory.registerSingleton("drlContextualRoleContributor",
                    new DrlContextualRoleContributor(jdbc.getDataSource(), Clock.systemUTC()));
            factory.registerSingleton("drlRoundReader",
                    new DrlRoundReader(jdbc, joined, authz, sync, studentReferences, json));
        });
        context.register(DrlRosterConfiguration.class, DrlAssignmentConfiguration.class);
        context.refresh();
        return context;
    }

    // A separate REQUIRES_NEW connection cannot see uncommitted synthetic data. Require the real outer
    // transaction for every operation, including receipt probes, so no benchmark write can persist.
    private PlatformTransactionManager joinFixtureTransaction() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return transactionManager.getTransaction(
                        new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_MANDATORY));
            }

            @Override
            public void commit(TransactionStatus status) {
                transactionManager.commit(status);
            }

            @Override
            public void rollback(TransactionStatus status) {
                transactionManager.rollback(status);
            }
        };
    }
}
