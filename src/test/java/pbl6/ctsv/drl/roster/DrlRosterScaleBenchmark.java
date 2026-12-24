package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.config.DrlAssignmentConfiguration;
import pbl6.ctsv.drl.config.DrlRosterConfiguration;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentRequest.ClassroomInput;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;
import pbl6.ctsv.drl.dto.roster.DrlRosterIndex;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Command;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Edit;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Mode;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Selection;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Candidate;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlReferenceSqlFixture;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader;
import pbl6.ctsv.drl.service.roster.DrlRosterCommands;
import pbl6.ctsv.drl.service.roster.DrlRosterQueries;
import pbl6.ctsv.drl.service.roster.DrlSavedRosterReader;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Opt-in service + SQL benchmark. Commits synthetic data on the guarded test DB. Excludes HTTP. */
@Tag("drl-sql")
class DrlRosterScaleBenchmark extends DrlReferenceSqlFixture {
    private static final int STUDENTS = 15_000;
    private static final int REGULAR = 360;
    private static final int CLASSES = 396;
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

    private long actor;
    private long cohortId;

    @BeforeAll
    void prepareSchool() {
        if (!Boolean.getBoolean("drl.benchmark.commit") || !Boolean.getBoolean("drl.benchmark.backup.verified")) {
            throw new IllegalStateException("Use Drl.Benchmark.ps1 -Scenario Roster with a verified test backup");
        }
        tx.executeWithoutResult(status -> {
            sourceId = insertSource();
            insertCheckpoints(sourceId, UUID.randomUUID(), DRL_READ_RESOURCES);
            seedSchool();
            actor = insert("INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", key());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2410", "2420", "2510"})
    void measureSchoolRoster(String semesterCode) throws IOException {
        long round = tx.execute(status -> {
            long term = semester(semesterCode, true);
            seedTerm(term);
            return createDraft(term);
        });
        try (var services = services(actor)) {
            measure(services, round);
        }
    }

    private void measure(AnnotationConfigApplicationContext services, long round) throws IOException {
        var queries = services.getBean(DrlRosterQueries.class);
        var commands = services.getBean(DrlRosterCommands.class);
        var saved = services.getBean(DrlSavedRosterReader.class);
        var assignments = services.getBean(DrlAssignmentReader.class);
        var changes = services.getBean(DrlAssignmentCommands.class);

        long start = System.nanoTime();
        var page = queries.preview(actor, round, ALL, null, 0, 50);
        long previewMs = elapsed(start);
        assertThat(page.items()).hasSize(50);
        assertThat(page.page().totalElements()).isEqualTo(STUDENTS);

        start = System.nanoTime();
        var filtered = queries.preview(actor, round, new Filter(null, null, cohortId, null, null), null, 0, 50);
        long cohortMs = elapsed(start);
        assertThat(filtered.page().totalElements()).isEqualTo(STUDENTS / 2);
        assertThat(filtered.items()).hasSize(50).extracting(Candidate::cohortId)
                .containsOnly(Long.toString(cohortId));
        start = System.nanoTime();
        var next = queries.preview(actor, round, ALL, null, 1, 50);
        long pageMs = elapsed(start);
        var firstIds = page.items().stream().map(Candidate::studentId).toList();
        assertThat(firstIds).doesNotHaveDuplicates();
        assertThat(next.items()).extracting(Candidate::studentId).hasSize(50)
                .doesNotHaveDuplicates().doesNotContainAnyElementsOf(firstIds);

        start = System.nanoTime();
        var index = queries.compact(actor, round);
        int indexBytes = json.writeValueAsBytes(index).length;
        long compactMs = elapsed(start);
        assertThat(index.groups()).hasSize(CLASSES);
        assertThat(index.groups().stream().filter(group -> group.classType() == ClassType.COMBINED))
                .hasSize(CLASSES - REGULAR);
        var ids = index.groups().stream().flatMap(group -> group.studentIds().stream()).map(Long::valueOf).toList();
        assertThat(ids).hasSize(STUDENTS).doesNotHaveDuplicates();
        var selection = new Selection(Mode.STUDENTS, null, List.of(), ids);
        start = System.nanoTime();
        var check = queries.check(actor, round, selection);
        long checkMs = elapsed(start);
        assertThat(check.eligibleCount()).isEqualTo(STUDENTS);
        long saveMs = save(commands, round, selection, STUDENTS, 0, STUDENTS);

        start = System.nanoTime();
        var summary = json.writeValueAsBytes(saved.summary(actor, round));
        long summaryMs = elapsed(start);
        var groups = json.readValue(summary, DrlRosterIndex.class).groups();
        assertThat(groups).hasSize(CLASSES);
        assertThat(groups.stream().mapToInt(group -> group.ballotIds().size()).sum()).isEqualTo(STUDENTS);

        start = System.nanoTime();
        var overview = assignments.view(actor, round, null, null);
        long assignmentMs = elapsed(start);
        var view = json.readTree(overview.body());
        assertThat(view.required("ballotCount").asInt()).isEqualTo(STUDENTS);
        assertThat(view.required("classScopes").size()).isEqualTo(CLASSES);
        assertThat(view.required("facultyScopes").size()).isEqualTo(FACULTIES);
        assertThat(view.path("allowedActions").path(0).asText()).isEqualTo("open");

        String code = "D-" + sourceId + "-" + STUDENTS;
        start = System.nanoTime();
        var lookup = saved.list(actor, round, ALL, code, true, 0, 15);
        long lookupMs = elapsed(start);
        assertThat(lookup.page().totalElements()).isEqualTo(1);
        assertThat(lookup.items().getFirst().studentCode()).isEqualTo(code);
        System.out.printf("DRL-SCALE commit students=%d classes=%d faculties=%d "
                        + "previewMs=%d compactMs=%d compactBytes=%d checkMs=%d saveMs=%d summaryMs=%d summaryBytes=%d "
                        + "assignmentsMs=%d assignmentsBytes=%d cohortMs=%d pageMs=%d lookupMs=%d%n",
                STUDENTS, CLASSES, FACULTIES, previewMs, compactMs, indexBytes, checkMs, saveMs, summaryMs, summary.length,
                assignmentMs, overview.body().length, cohortMs, pageMs, lookupMs);

        // Remove 20, add 10 explicitly, then select all with just 10 places left.
        var group = groups.getFirst();
        var removed = group.ballotIds().stream().limit(20).map(Long::valueOf).toList();
        edit(commands, round, new Edit(List.of(), removed, null));
        var ten = group.studentIds().stream().limit(10).map(Long::valueOf).toList();
        long smallMs = save(commands, round, new Selection(Mode.STUDENTS, null, List.of(), ten), 10, 0, STUDENTS - 10);
        long nearMs = save(commands, round, selection, 10, STUDENTS - 10, STUDENTS);
        checkDefaultsOnEdit(commands, saved, assignments, changes, round);
        var ready = assignments.view(actor, round, null, null);
        assertThat(json.readTree(ready.body()).path("allowedActions").path(0).asText()).isEqualTo("open");
        start = System.nanoTime();
        var opened = changes.open(actor, round, ready.etag());
        long openMs = elapsed(start);
        assertThat(json.readTree(opened.body()).required("status").asText()).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong='RL_MO_DOT' AND loai_doi_tuong='RLDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(round))).isOne();
        System.out.printf("DRL-SCALE commit smallMs=%d nearMs=%d openMs=%d%n", smallMs, nearMs, openMs);
    }

    private long save(DrlRosterCommands commands, long round, Selection selection, int added, int skipped, int total)
            throws IOException {
        var command = new Command(selection, Map.of(), Map.of());
        var key = UUID.randomUUID();
        long start = System.nanoTime();
        var result = commands.add(actor, round, key, command);
        long saveMs = elapsed(start);
        assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                .as("The save timing must include commit, outside the fixture transaction").isFalse();
        var receipt = json.readTree(result.body());
        assertThat(receipt.required("addedCount").asInt()).isEqualTo(added);
        assertThat(receipt.required("skippedCount").asInt()).isEqualTo(skipped);
        assertThat(receipt.required("firstSave").asBoolean()).isEqualTo(added == STUDENTS);
        assertThat(commands.receipt(actor, round, key)).isEqualTo(result.body());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) " + DrlRosterReadRepository.BALLOT_SCOPE + " WHERE k.DotID = ?",
                Integer.class, round)).isEqualTo(total);
        return saveMs;
    }

    private void edit(DrlRosterCommands commands, long round, Edit edit) throws IOException {
        long start = System.nanoTime();
        var preview = commands.previewEdit(actor, round, edit);
        long previewMs = elapsed(start);
        assertThat(preview.addedCount()).isEqualTo(edit.addStudentIds().size());
        assertThat(preview.removedCount()).isEqualTo(edit.removeBallotIds().size());
        start = System.nanoTime();
        var result = commands.edit(actor, round, UUID.randomUUID(), preview.changeToken(), edit);
        long editMs = elapsed(start);
        var receipt = json.readTree(result.body());
        assertThat(receipt.required("addedCount").asInt()).isEqualTo(preview.addedCount());
        assertThat(receipt.required("removedCount").asInt()).isEqualTo(preview.removedCount());
        System.out.printf("DRL-EDIT added=%d removed=%d previewMs=%d commitMs=%d%n",
                preview.addedCount(), preview.removedCount(), previewMs, editMs);
    }

    private void checkDefaultsOnEdit(DrlRosterCommands commands, DrlSavedRosterReader saved,
                                     DrlAssignmentReader assignments, DrlAssignmentCommands changes,
                                     long round) throws IOException {
        var groups = saved.summary(actor, round).groups();
        var kept = groups.getFirst();
        var scope = groups.stream().filter(group -> !group.facultyId().equals(kept.facultyId()))
                .findFirst().orElseThrow();
        var removed = groups.stream().filter(group -> group.facultyId().equals(scope.facultyId())).toList();
        var ballots = new ArrayList<Long>();
        var students = new ArrayList<Long>();
        for (var group : removed) {
            group.ballotIds().stream().map(Long::valueOf).forEach(ballots::add);
            group.studentIds().stream().map(Long::valueOf).forEach(students::add);
        }
        ballots.add(Long.valueOf(kept.ballotIds().getLast()));
        students.add(Long.valueOf(kept.studentIds().getLast()));
        var classroom = jdbc.queryForObject("""
                SELECT l.ID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, Long.class, round, Long.valueOf(kept.evaluationClassId()));
        var detail = assignments.view(actor, round, classroom, null);
        var row = json.readTree(detail.body());
        long leader = row.at("/leader/assigned/id").asLong();
        long advisor = row.at("/advisor/assigned/id").asLong();
        long manual = kept.studentIds().stream().mapToLong(Long::parseLong).filter(id -> id != leader)
                .findFirst().orElseThrow();
        changes.saveClass(actor, round, classroom, detail.etag(), new ClassroomInput(manual, null, null));

        edit(commands, round, new Edit(List.of(), ballots, null));
        edit(commands, round, new Edit(students, List.of(), null));
        var retained = assignments.view(actor, round, classroom, null);
        var after = json.readTree(retained.body());
        assertThat(after.at("/leader/assigned/id").asLong()).isEqualTo(manual);
        assertThat(after.at("/advisor/assigned").isNull()).isTrue();
        changes.saveClass(actor, round, classroom, retained.etag(), new ClassroomInput(manual, advisor, null));
        var restored = saved.summary(actor, round).groups();
        assertThat(restored).hasSize(CLASSES);
        assertThat(restored.stream().mapToInt(g -> g.ballotIds().size()).sum()).isEqualTo(STUDENTS);
        assertThat(restored.stream().flatMap(g -> g.studentIds().stream()).toList())
                .containsExactlyInAnyOrderElementsOf(groups.stream().flatMap(g -> g.studentIds().stream()).toList());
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

    private void seedSchool() {
        cohortId = cohort("2024", "2024", true);
        long otherCohort = cohort("2025", "2025", true);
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
                SELECT ?,CONCAT(N'L',a.n+1),CONCAT(N'Lớp ',a.n+1),u.id,IIF(a.n < ?,N'0',N'1'),N'HT1',1
                FROM numbers a JOIN dbo.don_vi u ON u.he_thong_nguon_id=? AND u.ma=CONCAT(N'K',(a.n + IIF(a.n < ?,0,1))%?+1)
                WHERE a.n < ?
                """, sourceId, REGULAR, sourceId, REGULAR, FACULTIES, CLASSES);
        // Bounded batches keep fixture generation independent of SQL Server catalog size and row ordering.
        for (int offset = 0; offset < STUDENTS; offset += SEED_BATCH) {
            jdbc.update(SEED_NUMBERS + """
                    INSERT dbo.sinh_vien(he_thong_nguon_id,mssv,ho_ten,lop_hien_tai_id,khoa_hoc_hien_tai_id,
                                         chuong_trinh_hien_tai_id,dang_hien_dien_nguon)
                    SELECT ?,CONCAT(N'D-',?,N'-',a.n+?+1),CONCAT(N'Sinh viên ',a.n+?+1),c.id,IIF(a.n%2=0,?,?),?,1
                    FROM numbers a JOIN dbo.lop_sinh_hoat c
                      ON c.he_thong_nguon_id=? AND c.ma=CONCAT(N'L',(a.n+?)%?+1)
                    WHERE a.n < ?
                    """, sourceId, sourceId, offset, offset, cohortId, otherCohort, program, sourceId, offset, REGULAR,
                    Math.min(SEED_BATCH, STUDENTS - offset));
        }
        jdbc.update("""
                INSERT dbo.can_bo(he_thong_nguon_id,don_vi_nguon_id,ma_cb,ho_ten,ma_chuc_vu_nguon,huu_tri_nguon)
                SELECT ?,id,CONCAT(N'TK',id),CONCAT(N'Trưởng khoa ',id),N'CV1209',N'0'
                FROM dbo.don_vi WHERE he_thong_nguon_id=?
                UNION ALL
                SELECT ?,khoa_quan_ly_id,CONCAT(N'GV',id),CONCAT(N'Giảng viên ',id),NULL,N'0'
                FROM dbo.lop_sinh_hoat WHERE he_thong_nguon_id=?
                """, sourceId, sourceId, sourceId, sourceId);
    }

    private void seedTerm(long term) {
        // Training classes remain HT1. The last 36 positions in each cycle go to combined classes.
        jdbc.update("""
                WITH placements AS (
                    SELECT id, (CONVERT(int,RIGHT(mssv,CHARINDEX('-',REVERSE(mssv))-1))-1) % ? AS slot
                    FROM dbo.sinh_vien WHERE he_thong_nguon_id=?
                )
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                              sinh_vien_id,lop_ren_luyen_id,dang_hien_dien_nguon)
                SELECT ?,CONCAT(N'P',?,N'-',s.id),?,s.id,c.id,1 FROM placements s
                JOIN dbo.lop_sinh_hoat c ON c.he_thong_nguon_id=? AND c.ma=CONCAT(N'L',s.slot+1)
                WHERE s.slot>=?
                """, CLASSES, sourceId, sourceId, term, term, sourceId, REGULAR);
        jdbc.update("""
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,sinh_vien_id,hoc_ky_id,hp_dang_ky,dang_hien_dien_nguon)
                SELECT ?,id,?,12,1 FROM dbo.sinh_vien WHERE he_thong_nguon_id=?
                """, sourceId, term, sourceId);
        jdbc.update("""
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id,lop_id,hoc_ky_id,can_bo_chu_nhiem_id)
                SELECT ?,l.id,?,cb.id FROM dbo.lop_sinh_hoat l JOIN dbo.can_bo cb
                  ON cb.he_thong_nguon_id=l.he_thong_nguon_id AND cb.ma_cb=CONCAT(N'GV',l.id)
                WHERE l.he_thong_nguon_id=?
                """, sourceId, term, sourceId);
        jdbc.update("""
                INSERT dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,lop_id,
                                         sinh_vien_id,ma_chuc_vu_nguon)
                SELECT ?,CONCAT(N'LT',?,N'-',COALESCE(p.lop_ren_luyen_id,s.lop_hien_tai_id)),?,
                       COALESCE(p.lop_ren_luyen_id,s.lop_hien_tai_id),MIN(s.id),N'LT'
                FROM dbo.sinh_vien s LEFT JOIN dbo.phan_lop_ren_luyen p
                  ON p.sinh_vien_id=s.id AND p.hoc_ky_id=? AND p.he_thong_nguon_id=s.he_thong_nguon_id
                WHERE s.he_thong_nguon_id=? GROUP BY COALESCE(p.lop_ren_luyen_id,s.lop_hien_tai_id)
                """, sourceId, term, term, term, sourceId);
    }

    private AnnotationConfigApplicationContext services(long actor) {
        var authz = mock(FoundationAuthzPort.class);
        when(authz.checkManagement(actor, DRL, DrlAccess.MANAGE)).thenReturn(AuthorizationDecision.allow());
        when(authz.resolveManagementPermissions(actor, DRL))
                .thenReturn(new EffectivePermissionView(Set.of(DrlAccess.MANAGE)));
        var context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(context);
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("jdbcTemplate", jdbc);
            factory.registerSingleton("objectMapper", json);
            factory.registerSingleton("transactionManager", transactionManager);
            factory.registerSingleton("foundationAuthzPort", authz);
            factory.registerSingleton("studentReferenceSource", studentReferences);
            factory.registerSingleton("staffReferenceSource", staffReferences);
            factory.registerSingleton("drlReferenceData", references);
            factory.registerSingleton("drlContextualRoleContributor",
                    new DrlContextualRoleContributor(jdbc.getDataSource(), Clock.systemUTC()));
            factory.registerSingleton("drlRoundReader",
                    new DrlRoundReader(new DrlRoundRepository(jdbc), transactionManager, authz, sync, studentReferences, json));
        });
        context.register(DrlRosterConfiguration.class, DrlAssignmentConfiguration.class);
        context.refresh();
        return context;
    }
}
