package pbl6.ctsv.drl.classroom;

import java.time.Clock;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@Tag("drl-sql")
class DrlResultScopeSqlIT {
    @Test
    void progressCountsOnlySignedSlotsAndRejectsAmbiguousRequests() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        var jdbc = new JdbcTemplate(source);
        var store = new DrlResultRepository(jdbc);
        new TransactionTemplate(new JdbcTransactionManager(source)).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var data = DrlDossierFixture.create(jdbc);
            DrlDossierFixture.closeClass(jdbc, data.root());
            long document = DrlDossierFixture.insert(jdbc,
                    "INSERT dbo.van_ban(ma_van_ban,ma_phan_he) VALUES(NEWID(),'DRL')");
            var original = DrlDossierFixture.original(jdbc, data.root(), 1, document, true,
                    DrlDossierFixture.HASH, true, "available");
            var versions = Set.of(original.version());
            assertThat(store.signedSlotCounts(versions)).isEmpty();
            String requestSql = "INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id) VALUES(NEWID(),?)";
            long request = DrlDossierFixture.insert(jdbc, requestSql, original.version());
            jdbc.update("""
                    INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,trang_thai)
                    VALUES (?,1,'signed'),(?,2,'prepared')
                    """, request, request);
            assertThat(store.signedSlotCounts(versions)).containsEntry(original.version(), 1);
            jdbc.update("""
                    UPDATE dbo.buoc_ky SET trang_thai=CASE thu_tu_ky WHEN 1 THEN N'SIGNED' ELSE N'signed ' END
                    WHERE yeu_cau_ky_id=?
                    """, request);
            assertThat(store.signedSlotCounts(versions)).containsEntry(original.version(), 0);
            jdbc.update(requestSql, original.version());
            assertThatThrownBy(() -> store.signedSlotCounts(versions))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(409);
                        assertThat(problem.errorCode()).isEqualTo("DOCUMENT_STATE_CONFLICT");
                    });
        });
    }

    @Test
    void managementProgressHidesExistingDraftEvenWithRoundRead() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        var jdbc = new JdbcTemplate(source);
        var manager = new JdbcTransactionManager(source);
        var store = new DrlResultRepository(jdbc);
        var authz = mock(FoundationAuthzPort.class);
        var students = mock(StudentReferenceSource.class);
        var actor = new FoundationAuthzPort.UserIdentity(11, null, 42L);
        when(authz.checkManagement(actor.userId(), FoundationAuthzPort.SubsystemCode.DRL, "drl.round.read"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        var results = new DrlResultService(store, new DrlClassRepository(jdbc), new DrlDossierRepository(jdbc),
                new DrlFormRepository(jdbc), authz, students, manager);
        var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
        var progress = new DrlProgressService(store, results, students, new ManagedDocuments(jdbc, files), manager);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var draft = DrlDossierFixture.createWithRevision(jdbc);
            assertThat(jdbc.queryForObject("SELECT TrangThai FROM dbo.RLDot WHERE ID=?",
                    Integer.class, draft.round())).isZero();
            assertThatThrownBy(() -> progress.progress(actor, draft.round(), null, null, 0, 20))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(404);
                        assertThat(problem.errorCode()).isEqualTo("RESOURCE_NOT_FOUND");
                    });
            verifyNoInteractions(students);
        });
    }

    @Test
    void filtersAndStatisticsCoverTheWholeScopeAcrossPages() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        var jdbc = new JdbcTemplate(source);
        var manager = new JdbcTransactionManager(source);
        var authz = mock(FoundationAuthzPort.class);
        var students = mock(StudentReferenceSource.class);
        when(authz.checkManagement(anyLong(), any(), anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(students.studentIdentities(anySet())).thenAnswer(call -> call.<Set<Long>>getArgument(0).stream()
                .collect(Collectors.toMap(id -> id, id -> new StudentReferenceSource.StudentIdentity(id, "S" + id, "Demo", null))));
        when(students.classIdentities(anySet())).thenAnswer(call -> call.<Set<Long>>getArgument(0).stream()
                .collect(Collectors.toMap(id -> id, id -> new StudentReferenceSource.TrainingClass(id, "C" + id, "Demo"))));
        when(students.unitIdentities(anySet())).thenAnswer(call -> call.<Set<Long>>getArgument(0).stream()
                .collect(Collectors.toMap(id -> id, id -> new StudentReferenceSource.ManagingUnit(id, "K" + id, "Demo", "199"))));
        var store = new DrlResultRepository(jdbc);
        var results = new DrlResultService(store, new DrlClassRepository(jdbc), new DrlDossierRepository(jdbc),
                new DrlFormRepository(jdbc), authz, students, manager);
        var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
        var documents = spy(new ManagedDocuments(jdbc, files));
        var progress = new DrlProgressService(store, results, students, documents, manager);
        var publication = new DrlPublicationService(new DrlPublicationRepository(jdbc), new DrlReviewRepository(jdbc),
                authz, students, manager, new DrlContextualRoleContributor(source, Clock.systemUTC()));
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var school = DrlResultBenchmarkFixture.school(jdbc, 3, 2, 1);
            var actor = school.readers().getFirst().actor();
            var first = progress.progress(actor, school.round(), null, null, 0, 1);
            assertThat(first.page().totalElements()).isEqualTo(3);
            assertThat(first.meta().get("studentCount")).isEqualTo(120L);
            long faculty = Long.parseLong(first.items().getFirst().facultyRoundId());
            var second = progress.progress(actor, school.round(), faculty, null, 1, 1);
            assertThat(second.page().totalElements()).isEqualTo(2);
            assertThat(second.meta().get("studentCount")).isEqualTo(85L);
            assertThat(second.items().getFirst().classRoundId()).isNotEqualTo(first.items().getFirst().classRoundId());
            var before = store.publishedRounds(school.term());
            DrlResultBenchmarkFixture.preparePublication(jdbc, school);
            var signed = progress.progress(actor, school.round(), null, null, 0, 1);
            assertThat(signed.meta().get("signedCount")).isEqualTo(15);
            assertThat(signed.items().getFirst().signedCount()).isEqualTo(5);
            assertThat(signed.items().getFirst().advisorConfirmed()).isTrue();
            var filtered = progress.progress(actor, school.round(), faculty, null, 1, 1);
            assertThat(filtered.meta().get("signedCount")).isEqualTo(10);
            assertThat(filtered.items().getFirst().signedCount()).isEqualTo(5);
            verify(documents, never()).describe(anyString(), anyCollection());
            publication.publish(actor.userId(), school.round());
            assertThat(store.published(before, 0, 50)).isEmpty();
            var page = results.semester(actor.userId(), school.term(), 2, 50);
            var stats = results.statistics(actor.userId(), school.term());
            var scoped = results.statistics(actor.userId(), school.term(), school.round());
            assertThat(scoped.scopeTotal()).isEqualTo(120);
            assertThat(scoped.catalog()).hasSize(3);
            assertThat(scoped.distribution()).isEqualTo(stats.distribution());
            assertThat(stats.faculties()).hasSize(2);
            assertThat(stats.classes()).hasSize(3);
            assertThat(stats.classes().stream().mapToLong(c -> c.total()).sum()).isEqualTo(120);
            var group = stats.classes().getFirst();
            var bucket = group.distribution().stream().filter(c -> c.count() > 0).findFirst().orElseThrow();
            var query = new DrlResultService.Query(null, Long.valueOf(group.facultyId()), Long.valueOf(group.classId()),
                    school.round(), bucket.label());
            var subset = results.semester(actor.userId(), school.term(), 0, 20, query);
            assertThat(subset.page().totalElements()).isEqualTo(bucket.count());
            assertThat(subset.meta().get("semesterTotal")).isEqualTo(120L);
            var code = page.items().getFirst().studentCode();
            var match = results.semester(actor.userId(), school.term(), 0, 20,
                    new DrlResultService.Query(code, null, null, null, null));
            assertThat(match.items().getFirst().studentCode()).isEqualTo(code);
            assertThat(page.items()).hasSize(20);
            assertThat(page.page().totalElements()).isEqualTo(120);
            assertThat(page.meta()).isEqualTo(results.semester(actor.userId(), school.term(), 0, 50).meta());
        });
    }
}
