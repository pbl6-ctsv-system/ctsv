package pbl6.ctsv.drl.service.results;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Count;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DrlResultServiceTest {
    private PlatformTransactionManager tx;
    private DrlResultRepository store;
    private FoundationAuthzPort authz;
    private DrlProgressService progress;
    private DrlResultService results;
    private StudentReferenceSource students;

    @BeforeEach
    void setup() {
        store = mock(DrlResultRepository.class);
        authz = mock(FoundationAuthzPort.class);
        tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkManagement(anyLong(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        students = mock(StudentReferenceSource.class);
        results = new DrlResultService(store, mock(DrlClassRepository.class), mock(DrlDossierRepository.class),
                mock(DrlFormRepository.class), authz, students, tx);
        progress = new DrlProgressService(store, results, mock(StudentReferenceSource.class),
                mock(ManagedDocuments.class), tx);
    }

    @Test
    void publishedSemesterNamesAreReadWithinTheCallerTransaction() {
        when(store.semesters()).thenReturn(List.of(5L));
        when(students.semesterIdentities(Set.of(5L))).thenReturn(Map.of(5L,
                new StudentReferenceSource.SemesterIdentity(5L, "2520", "Học kỳ II")));
        assertThat(results.semesters(1, 0, 20).items()).hasSize(1);
        var order = inOrder(tx, students);
        order.verify(tx).getTransaction(any());
        order.verify(students).semesterIdentities(Set.of(5L));
        order.verify(tx).commit(any());
    }

    @Test
    void publishedHistoryExposesOnlyTheOfficialResultWithoutRequiringALockedSnapshot() {
        when(store.publishedRounds(5L)).thenReturn(List.of(7L));
        when(store.distribution(List.of(7L))).thenReturn(List.of(new Count("Khá", 1)));
        when(store.published(List.of(7L), 0, 20)).thenReturn(List.of(new DrlResultRepository.Row(
                7, 8, 9, 10, 11, "75.0", "71.5", null, null, "Khá", null, "71.5", "Khá", true)));
        when(students.studentIdentities(Set.of(11L))).thenReturn(Map.of(11L,
                new StudentReferenceSource.StudentIdentity(11L, "SV11", "Sinh viên", 9L)));
        when(students.classIdentities(Set.of(9L))).thenReturn(Map.of(9L,
                new StudentReferenceSource.TrainingClass(9L, "L09", "Lớp 09")));

        var result = results.semester(1, 5, 0, 20).items().getFirst();
        var order = inOrder(tx, students);
        order.verify(tx).getTransaction(any());
        order.verify(students).studentIdentities(Set.of(11L));
        order.verify(students).classIdentities(Set.of(9L));
        order.verify(tx).commit(any());
        var json = new ObjectMapper();
        assertThat(json.valueToTree(result).properties()).containsExactlyInAnyOrderElementsOf(
                json.valueToTree(Map.of("roundId", "7", "classRoundId", "8", "classCode", "L09",
                        "studentId", "11", "studentCode", "SV11", "studentName", "Sinh viên", "finalScore", "71.5",
                        "finalRating", "Khá", "published", true, "allowedActions", List.of())).properties());
    }

    @Test
    void distributionRejectsUnknownOrNullRatingLabelWith409() {
        for (String label : new String[]{"Xuất sắc đặc biệt", null}) {
            assertThatThrownBy(() -> DrlResultService.distribution(List.of(new Count(label, 1)), 1))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(409);
                        assertThat(problem.errorCode()).isEqualTo("DRL_ROUND_RATING_SCALE_INVALID");
                    });
        }
    }

    @Test
    void progressReturns404WhenManagementQueriesDraftOrMissingRound() {
        var actor = new UserIdentity(11, null, 42L);
        assertThatThrownBy(() -> progress.progress(actor, 999L, null, null, 0, 20))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(404);
                    assertThat(problem.errorCode()).isEqualTo("RESOURCE_NOT_FOUND");
                });
    }
}
