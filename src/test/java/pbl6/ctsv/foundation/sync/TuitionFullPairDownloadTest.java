package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TuitionFullPairDownloadTest {
    ObjectNode page(String resource,String id,String period,String money,String cursor) throws Exception {
        var data=SyncTestSupport.wireFixture(resource).put("semester_code",period)
                .put("plan_source_id",period).put(resource.equals(SyncResourceRegistry.TUITION_PAID)?"paid_amount":"due_amount",money);
        var p=SyncTestSupport.wirePage(data);
        p.put("export_id","22222222-2222-4222-8222-222222222222");
        ((ObjectNode)p.path("items").get(0)).put("source_id",id);
        if(cursor==null)p.putNull("next_cursor");else p.put("next_cursor",cursor);
        return p;
    }

    @Test void fullHttpExportsKeepRawSummerThenConsumerSumsBothWithoutADatabase() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var requests=new ArrayList<String>();
        for(String resource:SyncResourceRegistry.TUITION_PAIR) {
            server.createContext(SyncResourceRegistry.entry(resource).sourceUrl(),exchange->{
                try {
                    assertThat(exchange.getRequestHeaders().getFirst("X-Service-Key")).isEqualTo("test-only");
                    String query=exchange.getRequestURI().getRawQuery(); requests.add(query);
                    assertThat(query).doesNotContain("since_version");
                    boolean next=query.contains("cursor=");
                    var response=page(resource,next?"2":"1",next?"2521":"2520",next?"2.5":"10",next?null:"second");
                    byte[] body=response.toString().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type","application/json");
                    exchange.getResponseHeaders().set("Cache-Control","no-store");
                    exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);
                } catch(Exception e) { throw new RuntimeException(e); }
                finally {exchange.close();}
            });
        }
        server.start();
        try {
            var totals=new TuitionAggregation(); var active=new ArrayList<TuitionFullPairSync.Export>();
            int[] guards={0};
            for(String resource:SyncResourceRegistry.TUITION_PAIR) {
                try(var client=new CtHttpClient(URI.create("http://127.0.0.1:"+server.getAddress().getPort()),resource,"test-only",500)) {
                    var result=TuitionFullPairSync.download(client,resource,totals,resource.equals(SyncResourceRegistry.TUITION_PAID),
                            ()->guards[0]++,p->{},active);
                    assertThat(result.count()).isEqualTo(2);
                }
            }
            assertThat(guards[0]).isEqualTo(4);
            assertThat(requests).hasSize(4);
            assertThat(totals.rows()).hasSize(1);
            assertThat(totals.rows().getFirst().paid()).isEqualByComparingTo("12.5");
            assertThat(totals.rows().getFirst().due()).isEqualByComparingTo("12.5");
        } finally {server.stop(0);}
    }

    @Test void refusesMetadataChangeAcrossPagesBeforeAnyPublication() throws Exception {
        var first=page(SyncResourceRegistry.TUITION_PAID,"1","2520","1","next");
        var next=page(SyncResourceRegistry.TUITION_PAID,"2","2521","1",null).put("to_version","999");
        assertRejected(first,next,"metadata changed");
    }
    @Test void refusesDuplicateSourceIdAcrossPages() throws Exception {
        assertRejected(page(SyncResourceRegistry.TUITION_PAID,"1","2520","1","next"),
                page(SyncResourceRegistry.TUITION_PAID,"1","2521","1",null),"order changed");
    }
    @Test void refusesEmptyNonTerminalPage() throws Exception {
        var first=page(SyncResourceRegistry.TUITION_PAID,"1","2520","1","next");first.withArray("items").removeAll();
        assertRejected(first,first,"bounds exceeded");
    }
    @Test void requiresPairAndRejectsGenericRawToAggregateMapping() {
        assertThatThrownBy(()->SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.CUSTOM,List.of(SyncResourceRegistry.TUITION_DUE)))
                .isInstanceOf(SyncErrors.SyncException.class);
        assertThat(SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.CUSTOM,SyncResourceRegistry.TUITION_PAIR))
                .containsExactlyElementsOf(SyncResourceRegistry.TUITION_PAIR);
        assertThatThrownBy(()->new JdbcFoundationTarget(SyncResourceRegistry.TUITION_PAID))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("full-pair");
        assertThat(SyncResourceRegistry.entry(SyncResourceRegistry.TUITION_PAID).parents()).containsExactly("plans","students");
    }
    void assertRejected(JsonNode first,JsonNode next,String message) {
        var client=mock(CtHttpClient.class);
        when(client.firstPage(isNull(),isNull(),any())).thenReturn(first);
        when(client.next(anyString(),any())).thenReturn(next);
        assertThatThrownBy(()->TuitionFullPairSync.download(client,SyncResourceRegistry.TUITION_PAID,new TuitionAggregation(),true,
                ()->{},p->{},new ArrayList<>())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
