package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.evaluation.EvaluationService;
import pbl6.ctsv.mghp.service.evidence.EvidenceEvaluationAccess;
import pbl6.ctsv.mghp.service.source.MghpTrainingSourceService;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;

class SisRevisionSourceTest {
    @Test void revisingAConvertedLegacyAssessmentCapturesSisAgainWithoutRequiringAManualResolution() {
        var repository = mock(EvaluationRepository.class);
        var intake = mock(IntakeRepository.class);
        var evidence = mock(EvidenceEvaluationAccess.class);
        var training = mock(MghpTrainingSourceService.class);
        var old = new EligibilityEvaluation();
        old.id=17L; old.applicationId=77L; old.submissionId=88L; old.studentId=71L; old.processId=81L;
        old.semesterId=2610L; old.policyVersionId=101L; old.scopeCode="HP"; old.evidenceContextId=5L;
        old.status="confirmed"; old.current=true; old.revision=1; old.trainingSourceJson="original-sis-observation";
        when(repository.findDanhGiaDieuKienForEvaluationLocked(17)).thenReturn(Map.of("evidenceContext",5L));
        when(repository.evaluation(17)).thenReturn(old);
        when(repository.chain(old)).thenReturn(List.of(old));
        doAnswer(call -> { EligibilityEvaluation next=call.getArgument(0); next.id=18L; return null; }).when(repository).save(any(EligibilityEvaluation.class));
        var root = new IntakeApplication(); root.processId=81L;
        when(intake.root(77)).thenReturn(root);
        doAnswer(call -> { EligibilityEvaluation next=call.getArgument(0); next.studentId=71L; return null; }).when(evidence).source(any());
        when(training.program(null,81L)).thenReturn(3001L);
        var observed = new TrainingSourceSnapshot(1,"71","2610","1","epoch","student","hash","time","reference",
                new TrainingSourceSnapshot.Reference("3001","CNTT","Công nghệ thông tin"),null,null,"DANG_HOC","2610","2022-09-01",null,null,List.of(),List.of());
        when(training.capture(71,2610)).thenReturn(observed);
        when(training.encode(observed)).thenReturn("new-sis-observation");
        var service=spy(new EvaluationService(repository,intake,mock(IntakeConfiguration.class),new ObjectMapper(),Clock.systemUTC(),null,evidence,training));
        var body=new java.util.LinkedHashMap<String,Object>();
        body.putAll(Map.of("applicationId","77","submissionId","88","processId","81","semesterId","2610","policyVersionId","101","scopeCode","HP"));
        body.put("trainingResolution",null); body.put("criteria",List.of()); body.put("evidence",List.of()); body.put("eligiblePeriods",List.of());
        doReturn(new ApplicationDetail(body,"\"etag\"")).when(service).view(any());
        var actor=new pbl6.ctsv.foundation.api.FoundationAccess.Identity(3L,null,null);
        service.revision(actor,17,"Đối chiếu lại","\"etag\"");
        var saved=ArgumentCaptor.forClass(EligibilityEvaluation.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().trainingSourceJson).isEqualTo("new-sis-observation");
        assertThat(saved.getValue().previousId).isEqualTo(17L);
        assertThat(old.trainingSourceJson).isEqualTo("original-sis-observation");
    }
}
