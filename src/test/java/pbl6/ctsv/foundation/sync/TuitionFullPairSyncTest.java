package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Unit tests for TuitionFullPairSync orchestration boundary using HTTP/store doubles (real SQL/HTTP covered in SyncTwoBackendHttpIT). */
class TuitionFullPairSyncTest {
    final DurableSyncStore store=mock(DurableSyncStore.class);
    final Connection connection=mock(Connection.class);
    final List<String> events=new ArrayList<>();

    DurableSyncStore.Lease lease(String resource) throws Exception {
        var constructor=DurableSyncStore.Lease.class.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var lease=spy((DurableSyncStore.Lease)constructor.newInstance(store,connection,1L,resource,"test-lock",UUID.randomUUID(),1L,null,null,null));
        doNothing().when(lease).beforeHttp();doNothing().when(lease).close();
        when(store.state(lease)).thenReturn(new DurableSyncStore.ResourceState(new DurableSyncStore.Checkpoint(SyncTestSupport.DEFAULT_EPOCH,0),false,null,null));
        when(store.beginRun(eq(lease),any(),isNull())).thenAnswer(a->UUID.randomUUID());
        return lease;
    }

    ObjectNode page(String resource,String upper,boolean malformed,boolean negativeDue) throws Exception {
        var data=SyncTestSupport.wireFixture(resource);
        if(negativeDue && resource.equals(SyncResourceRegistry.TUITION_DUE))data.put("due_amount","-123.5");
        if(malformed)data.put("unexpected",true);
        return SyncTestSupport.wirePage(data).put("source_epoch",SyncTestSupport.DEFAULT_EPOCH.toString()).put("to_version",upper);
    }

    void run(boolean mismatch,boolean malformed) throws Exception {
        run(mismatch,malformed,false);
    }
    void run(boolean mismatch,boolean malformed,boolean negativeDue) throws Exception {
        var paid=lease(SyncResourceRegistry.TUITION_PAID);var due=lease(SyncResourceRegistry.TUITION_DUE);
        when(store.acquire(1,SyncResourceRegistry.TUITION_PAID)).thenReturn(paid);
        when(store.acquireTuitionCompanion(paid)).thenReturn(due);
        when(store.finishTuitionPair(eq(paid),eq(due),any(),any(),any(),any(),anyLong(),anyLong(),anyString(),any()))
                .thenAnswer(a->{
                    events.add("COMMIT_PAIR");
                    var report=SyncTestSupport.JSON.readTree((String)a.getArgument(8));
                    assertThat(report.path("publishedGroups").asInt()).isOne();
                    assertThat(report.path("negativeDuePolicy").asText()).isEqualTo("KEEP_SIGNED");
                    assertThat(report.path("negativeDueGroupCount").asInt()).isEqualTo(negativeDue?1:0);
                    assertThat(report.has("skippedGroups")).isFalse();
                    return new DurableSyncStore.Outcome(a.getArgument(2),true,1,SyncTestSupport.DEFAULT_EPOCH,12);
                });
        try(var clients=mockConstruction(CtHttpClient.class,(client,context)->{
            String resource=(String)context.arguments().get(1);
            when(client.firstPage(isNull(),isNull(),any())).thenAnswer(a->{
                events.add("GET:"+resource);
                return page(resource,mismatch&&resource.equals(SyncResourceRegistry.TUITION_DUE)?"13":"12",
                        malformed&&resource.equals(SyncResourceRegistry.TUITION_DUE),negativeDue);
            });
            doAnswer(a->{events.add("COMPLETE:"+resource);return null;}).when(client).completeBestEffort(any(),any());
        })) {
            var service=new TuitionFullPairSync(store,URI.create("http://127.0.0.1"),"test-only",1);
            if(mismatch || malformed)assertThatThrownBy(()->service.sync(null,null)).isInstanceOf(RuntimeException.class);
            else assertThat(service.sync(null,null).complete()).isTrue();
        }
        verifyNoInteractions(connection);
    }

    @Test void publishesOnlyAfterBothFullDownloadsAndCompletesExportsAfterThePairCommit() throws Exception {
        run(false,false);
        assertThat(events).containsExactly("GET:tuition-paid-lines","GET:tuition-due-lines","COMMIT_PAIR",
                "COMPLETE:tuition-paid-lines","COMPLETE:tuition-due-lines");
    }
    @Test void negativeDueIsIncludedInPublishedGroupsAndReportedAsStored() throws Exception {
        run(false,false,true);
        assertThat(events).contains("COMMIT_PAIR");
    }
    @Test void differentUpperRetriesTheWholePairThreeTimesAndNeverPublishesEitherSide() throws Exception {
        run(true,false);
        assertThat(events.stream().filter(s->s.startsWith("GET:")).count()).isEqualTo(6);
        assertThat(events).doesNotContain("COMMIT_PAIR");
        verify(store,times(6)).fail(any(),any(),isNull(),anyString(),anyString());
    }
    @Test void schemaFailureOnTheSecondSidePreservesThePreviousPairAndReleasesBothExports() throws Exception {
        run(false,true);
        assertThat(events).containsExactly("GET:tuition-paid-lines","GET:tuition-due-lines",
                "COMPLETE:tuition-paid-lines","COMPLETE:tuition-due-lines");
        verify(store,times(2)).fail(any(),any(),isNull(),anyString(),anyString());
    }
}
