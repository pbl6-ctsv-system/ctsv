package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.shared.ca.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class KyBienBanWorkerTest {
    @Test void unclaimedStepsHaveNoPresetEmail() {
        f.prepare();
        assertThat(f.steps).allMatch(step -> step.email == null);
    }

    @Test void changedEmailStopsBeforeContactingCa() {
        f.prepare();
        f.enqueue(1);
        assertThat(f.steps.getFirst().email).isEqualTo("member11@example.test");
        when(f.signing.lockForSigning(eq(11L),any())).thenReturn(Optional.empty());
        worker.run(8);
        verify(f.ca,never()).certificates(anyString());
        verify(f.ca,never()).sign(any(),any(),anyString(),anyString(),any());
    }

    @TempDir Path root;
    MinutesSigningFixture f;
    KyBienBanWorker worker;
    @BeforeEach void setup()throws Exception{f=new MinutesSigningFixture();worker=new KyBienBanWorker(f.service,new CaSigningCheckpoint(root,f.json),Clock.fixed(f.now,java.time.ZoneOffset.UTC));}
    @Test void threeOrderedStepsReuseEForThirdAndPreserveEveryPriorSignatureAndAudit() {
        f.prepare();assertThatThrownBy(()->f.read(13)).isInstanceOf(HocBongFailure.class);
        for(int order=1;order<=3;order++){
            var accepted=f.enqueue(order);assertThat(accepted.detail().currentStep()).isEqualTo(order);assertThat(accepted.detail().state()).isEqualTo("queued");
            assertThat(worker.run(8)).isTrue();assertThat(f.steps.get(order-1).phase).isEqualTo("completed");
            var bytes=f.pdfs.get(f.steps.get(order-1).output).bytes();assertThat(CaPdfSignatureVerifier.verify(bytes).signatures()).hasSize(order);
            if(order>1)assertThat(f.steps.get(order-1).input).isEqualTo(f.steps.get(order-2).output);
        }
        assertThat(f.read(11).state()).isEqualTo("completed");assertThat(f.steps.stream().map(s->s.certificate)).containsExactly(f.e,f.c,f.e);
        assertThat(f.events.stream().filter(e->e.hanhDong().equals("minutes-signing.completed")).map(e->e.vaiTroId())).containsExactly(111L,112L,113L);
        verify(f.ca,times(3)).sign(any(),any(),anyString(),anyString(),any());assertThat(worker.run(8)).isFalse();
    }
    @Test void timeoutAfterSignIntentStopsWithoutRepeatingPost() {
        f.prepare();f.enqueue(1);doThrow(new CaFailure("CA_TIMEOUT",0,true)).when(f.ca).sign(any(),any(),anyString(),anyString(),any());
        assertThat(worker.run(8)).isTrue();assertThat(f.steps.getFirst().phase).isEqualTo("unknown");assertThat(worker.run(8)).isFalse();
        assertThat(f.read(11).canRecover()).isFalse();verify(f.ca,times(1)).sign(any(),any(),anyString(),anyString(),any());
    }
    @Test void definitiveProviderRejectionAllowsExplicitRecoveryWithoutDiscardingUploadedInput() {
        f.prepare();f.enqueue(1);doThrow(new CaFailure("CA_VALIDATION_ERROR",400,false)).when(f.ca).sign(any(),any(),anyString(),anyString(),any());
        worker.run(8);assertThat(f.steps.getFirst().phase).isEqualTo("uploaded");assertThat(f.read(11).canRecover()).isTrue();assertThat(worker.run(8)).isFalse();
        var d=f.read(11);f.service.recover(f.caller(11),()->new KyBienBanService.Recover(8,d.etag()));assertThat(f.steps.getFirst().error).isNull();
    }
    @Test void revocationBeforeDispatchDoesNotCallCaOrCreateUnknown() {
        f.prepare();f.enqueue(1);f.permitted=false;worker.run(8);assertThat(f.steps.getFirst().phase).isEqualTo("queued");assertThat(f.steps.getFirst().error).isNotNull();
        verifyNoInteractions(f.ca);assertThat(f.events.getLast().vaiTroId()).isEqualTo(111L);
    }
    @Test void disablingSigningAfterEnqueuePreventsProviderDispatch() {
        f.prepare();f.enqueue(1);f.env.setProperty("ctsv.hocbong.signing.enabled","false");worker.run(8);
        assertThat(f.steps.getFirst().phase).isEqualTo("queued");assertThat(f.steps.getFirst().error).isEqualTo("SIGNING_CONFIGURATION_REQUIRED");verifyNoInteractions(f.ca);
    }
    @Test void crashAtIntentNeverRepeatsPost() {
        f.prepare();f.enqueue(1);f.steps.getFirst().phase="upload_intent";
        assertThat(worker.run(8)).isFalse();assertThat(f.steps.getFirst().phase).isEqualTo("unknown");verifyNoInteractions(f.ca);
    }
    @Test void corruptReceiptAfterCrashStopsVisiblyWithoutPollingForeverOrPostingAgain()throws Exception {
        f.prepare();f.enqueue(1);var step=f.steps.getFirst();step.phase="sign_intent";Files.writeString(root.resolve(step.operation+".json"),"{corrupt");
        assertThat(worker.run(8)).isFalse();assertThat(step.phase).isEqualTo("unknown");assertThat(step.error).isEqualTo("CA_CHECKPOINT_INVALID");
        assertThat(f.read(11).state()).isEqualTo("stopped");assertThat(worker.run(8)).isFalse();verifyNoInteractions(f.ca);
    }
    @Test void receiptSurvivesUnavailableCheckpointDisk()throws Exception {
        f.prepare();f.enqueue(1);try(var contents=Files.list(root)){for(var path:contents.toList())Files.delete(path);}Files.delete(root);
        assertThat(worker.run(8)).isTrue();assertThat(f.steps.getFirst().phase).isEqualTo("completed");assertThat(f.steps.getFirst().receipt).isNotNull();
    }
    @Test void storageFailureAfterReceiptResumesWithoutSigningAgain() {
        f.prepare();f.enqueue(1);
        var first=new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(i->{if(first.getAndSet(false))throw new IllegalStateException("synthetic storage outage");return f.store(i);}).when(f.files).store(anyString(),any(),anyLong(),any(),anyString());
        worker.run(8);assertThat(f.steps.getFirst().phase).isEqualTo("receipt");assertThat(f.steps.getFirst().receipt).isNotNull();assertThat(f.read(11).canRecover()).isTrue();
        var d=f.read(11);f.service.recover(f.caller(11),()->new KyBienBanService.Recover(8,d.etag()));worker.run(8);assertThat(f.steps.getFirst().phase).isEqualTo("completed");
        verify(f.ca,times(1)).sign(any(),any(),anyString(),anyString(),any());verify(f.ca,times(1)).upload(any(),anyString(),any());
    }
}
