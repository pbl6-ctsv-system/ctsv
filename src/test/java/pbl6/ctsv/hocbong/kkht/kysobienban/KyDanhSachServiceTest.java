package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.api.PhienHoiDongAccess;
import pbl6.ctsv.shared.ca.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class KyDanhSachServiceTest {
    @TempDir Path checkpoint;
    MinutesSigningFixture f;TepHocBongService uploads;JdbcTemplate jdbc;KyDanhSachService lists;
    @BeforeEach void setup()throws Exception{
        f=new MinutesSigningFixture(KyHoSoPlan.AWARDS);uploads=mock(TepHocBongService.class);jdbc=mock(JdbcTemplate.class);
        lists=new KyDanhSachService(f.service,jdbc,mock(TaiLieuService.class),uploads,f.authz,f.identities,f.auth,mock(PhienHoiDongAccess.class));
    }
    @Test void uploadGateRunsBeforeReceivingOrStoringAnyPdf(){
        var tag=f.read(11).etag();
        assertThatThrownBy(()->lists.upload(f.caller(11),()->new KyDanhSachService.Upload(8,UUID.randomUUID(),tag,null))).hasMessage("MINUTES_NOT_SIGNED");
        verifyNoInteractions(uploads);verify(f.files,never()).operation(anyString(),any(),anyLong());
    }
    @Test void cvCanPrepareButCannotSignEitherListStep(){
        f.prepare();assertThat(f.read(11).steps()).hasSize(2);assertThat(f.read(11).canSign()).isFalse();
        assertThatThrownBy(()->sign(11,1)).hasMessage("FORBIDDEN");verifyNoInteractions(f.ca);
    }
    @Test void bothListStepsReuseWorkerAndSaveEachVerifiedOutputBeforeAdvancing(){
        f.prepare();var worker=new KyBienBanWorker(f.service,new CaSigningCheckpoint(checkpoint,f.json),Clock.fixed(f.now,java.time.ZoneOffset.UTC));
        sign(12,1);assertThat(worker.run(8)).isTrue();String first=f.read(12).steps().getFirst().output().id();assertThat(f.read(13).input().id()).isEqualTo(first);
        sign(13,2);assertThat(worker.run(8)).isTrue();var result=f.read(11);
        assertThat(result.state()).isEqualTo("completed");assertThat(result.steps()).extracting(KyBienBanDtos.Step::email).containsExactly("member12@example.test","member13@example.test");
        assertThat(result.input()).isEqualTo(result.steps().getLast().output());verify(f.ca,times(2)).sign(any(),any(),anyString(),anyString(),any());
        assertThat(f.events.stream().filter(e->e.hanhDong().equals("awards-signing.completed"))).hasSize(2);
    }
    @Test void noPdfMeansNoPreparationAndNoSelectableInput(){
        when(f.repo.source(8)).thenReturn(new KyBienBanRepository.Source(f.source.review(),2,"Round",0,f.source.context()));
        var v=f.read(11);assertThat(v.original()).isNull();assertThat(v.input()).isNull();assertThat(v.canPrepare()).isFalse();assertThat(v.canSign()).isFalse();
        assertThatThrownBy(f::prepare).hasMessage("LIST_PDF_REQUIRED");
    }
    @Test void publicationCannotCreateAnythingBeforeBothListSignatures(){
        when(f.repo.minutesCompleted(8)).thenReturn(true);f.prepare();var tag=f.read(11).etag();
        assertThatThrownBy(()->lists.publish(f.caller(11),()->new KyDanhSachService.Publish(8,UUID.randomUUID(),tag))).hasMessage("SIGNING_NOT_READY");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void aSponsoredPublicationKeyCannotReplayAsKkht(){
        when(f.repo.minutesCompleted(8)).thenReturn(true);f.prepare();
        when(jdbc.queryForList(anyString(),eq(Long.class),eq(11L),any())).thenReturn(Collections.singletonList(null));
        assertThatThrownBy(()->lists.publish(f.caller(11),()->new KyDanhSachService.Publish(8,UUID.randomUUID(),f.read(11).etag()))).hasMessage("KEY_REUSED");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void deputyCannotPublishEvenWithAConfiguredPermission(){
        f.prepare();assertThatThrownBy(()->lists.publish(f.caller(12),()->new KyDanhSachService.Publish(8,UUID.randomUUID(),f.read(12).etag()))).hasMessage("FORBIDDEN");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void storedOperationWithoutAnOriginalBusinessIntentCannotBeAdopted(){
        when(f.repo.minutesCompleted(8)).thenReturn(true);var key=UUID.randomUUID();var tag=f.read(11).etag();
        when(f.files.operation(anyString(),eq(key),anyLong())).thenReturn(new pbl6.ctsv.shared.files.ManagedFiles.Operation(key,"ready",new pbl6.ctsv.shared.files.ManagedFiles.Info(900,11L,"original.pdf",100,"a".repeat(64),true)));
        assertThatThrownBy(()->lists.bindStored(f.caller(11),()->new KyDanhSachService.Publish(8,key,tag))).hasMessage("KEY_REUSED");
    }
    @Test void missingUploadEtagIsPreconditionFailureBeforeAnyIntentOrStorage(){
        when(f.repo.minutesCompleted(8)).thenReturn(true);
        assertThatThrownBy(()->lists.upload(f.caller(11),()->new KyDanhSachService.Upload(8,UUID.randomUUID(),null,null))).hasMessage("PRECONDITION_REQUIRED");
        verifyNoInteractions(uploads);verify(f.audit,never()).ghi(any());
    }
    private void sign(long user,int order){var d=f.read(user);f.service.sign(f.caller(user),()->new KyBienBanService.Sign(8,order,new KyBienBanDtos.Command(new CaPdfPreflight.Box(1,40,50+order*100,150,50)),UUID.randomUUID(),d.etag()));}
}
