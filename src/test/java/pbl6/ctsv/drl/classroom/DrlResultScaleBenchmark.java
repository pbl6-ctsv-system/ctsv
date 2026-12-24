package pbl6.ctsv.drl.classroom;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.classroom.DrlResultBenchmarkFixture.Reader;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Tag("drl-sql")
class DrlResultScaleBenchmark {
    private record Measurement(String operation, int readers, int samples, long p95Nanos, long maxNanos) {}
    private final List<Measurement> measurements = new ArrayList<>();

    @Test
    void twentyConcurrentReaders() throws Exception {
        if (!Boolean.getBoolean("drl.benchmark.commit") || !Boolean.getBoolean("drl.benchmark.backup.verified")) {
            throw new IllegalStateException("Run the guarded benchmark with -Scenario Results");
        }
        var source = DrlScoringBenchmarkValidation.validatedSource();
        var jdbc = new JdbcTemplate(source);
        var manager = new JdbcTransactionManager(source);
        var tx = new TransactionTemplate(manager);
        var school = tx.execute(status -> DrlResultBenchmarkFixture.school(jdbc));
        var access = mock(FoundationAuthzPort.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(access.checkManagement(anyLong(), any(), anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        var students = references();
        var classes = new DrlClassRepository(jdbc);
        var forms = new DrlFormRepository(jdbc);
        var personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), forms, manager, access, students);
        var classroom = new DrlClassService(classes, forms, manager, access, students, mock(StaffReferenceSource.class));
        var store = new DrlResultRepository(jdbc);
        var results = new DrlResultService(store, classes, new DrlDossierRepository(jdbc), forms, access, students, manager);
        var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
        var progress = new DrlProgressService(store, results, students, new ManagedDocuments(jdbc, files), manager);
        measure("personal", school.readers(), reader ->
                assertThat(personal.detail(reader.actor(), reader.ballot()).ballot().ballotId())
                        .isEqualTo(Long.toString(reader.ballot())));
        tx.executeWithoutResult(status -> DrlResultBenchmarkFixture.preparePublication(jdbc, school));
        measure("progress", school.readers(), reader -> {
            var page = progress.progress(reader.actor(), school.round(), null, null, 0, 50);
            assertThat(page.page().totalElements()).isEqualTo(400);
            assertThat(page.meta().get("studentCount")).isEqualTo(14300L);
            assertThat(page.meta().get("signedCount")).isEqualTo(2000);
            assertThat(page.items()).allMatch(row -> row.signedCount() == 5 && row.advisorConfirmed());
            assertThat(page.items()).hasSize(50);
        });
        var publication = new DrlPublicationService(new DrlPublicationRepository(jdbc), new DrlReviewRepository(jdbc),
                access, students, manager, new DrlContextualRoleContributor(source, Clock.systemUTC()));
        publication.publish(school.readers().getFirst().actor().userId(), school.round());
        measure("class", school.readers(), reader ->
                assertThat(classroom.ballots(reader.actor(), reader.root(), "", "ALL", 0, 50).items()).hasSize(50));
        measure("semester", school.readers(), reader -> {
            var page = results.semester(reader.actor().userId(), school.term(), 0, 50);
            assertThat(page.page().totalElements()).isEqualTo(14300);
            assertThat(page.items()).hasSize(50);
        });
        assertThat(measurements).allSatisfy(row -> assertThat(row.p95Nanos()).isLessThanOrEqualTo(2_000_000_000L));
    }

    private void measure(String name, List<Reader> readers, Consumer<Reader> operation) throws Exception {
        assertThat(readers).hasSize(20);
        operation.accept(readers.getFirst());
        var samples = new ArrayList<Long>();
        try (var workers = Executors.newFixedThreadPool(20)) {
            for (int batch = 0; batch < 5; batch++) {
                var ready = new CountDownLatch(20);
                var start = new CountDownLatch(1);
                var futures = readers.stream().map(reader -> workers.submit(() -> {
                    ready.countDown();
                    if (!start.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for all 20 readers");
                    }
                    long begin = System.nanoTime();
                    operation.accept(reader);
                    return System.nanoTime() - begin;
                })).toList();
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                for (var future : futures) {
                    samples.add(future.get(60, TimeUnit.SECONDS));
                }
            }
        }
        Collections.sort(samples);
        assertThat(samples).hasSize(100);
        measurements.add(new Measurement(name, 20, samples.size(), samples.get(94), samples.getLast()));
        var output = Path.of(System.getProperty("drl.benchmark.output"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.toFile(), measurements);
    }

    private static StudentReferenceSource references() {
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(anySet())).thenAnswer(call -> map(call.getArgument(0),
                id -> new StudentReferenceSource.StudentIdentity(id, "S" + id, "Synthetic", null)));
        when(students.classIdentities(anySet())).thenAnswer(call -> map(call.getArgument(0),
                id -> new StudentReferenceSource.TrainingClass(id, "C" + id, "Synthetic")));
        when(students.unitIdentities(anySet())).thenAnswer(call -> map(call.getArgument(0),
                id -> new StudentReferenceSource.ManagingUnit(id, "U" + id, "Synthetic", "199")));
        return students;
    }

    private static <T> Map<Long, T> map(Set<Long> keys, LongFunction<T> create) {
        return keys.stream().collect(Collectors.toMap(key -> key, key -> create.apply(key)));
    }
}
