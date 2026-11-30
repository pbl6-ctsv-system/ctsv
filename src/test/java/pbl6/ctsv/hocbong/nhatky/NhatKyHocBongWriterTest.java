package pbl6.ctsv.hocbong.nhatky;
import pbl6.ctsv.hocbong.nhatky.entity.NhatKyHocBong;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class NhatKyHocBongWriterTest {
    @Test void serializesUnchangedEventMetadataAndFlushesInCallerContext(){
        var em=mock(EntityManager.class);var writer=new NhatKyHocBongWriter(em,new ObjectMapper());
        var now=OffsetDateTime.parse("2026-11-30T00:00:00Z");var correlation=UUID.randomUUID();
        writer.ghi(new NhatKyHocBongWriter.SuKien(3,4L,"kkht_dot_xet",5,"semester:2","round.inputs-updated",null,Map.of("inputRevision",2),now,correlation));
        var captured=org.mockito.ArgumentCaptor.forClass(NhatKyHocBong.class);var order=inOrder(em);order.verify(em).persist(captured.capture());order.verify(em).flush();
        var row=captured.getValue();assertThat(row.getUserId()).isEqualTo(3);assertThat(row.getRoleId()).isEqualTo(4);
        assertThat(row.getObjectType()).isEqualTo("kkht_dot_xet");assertThat(row.getObjectId()).isEqualTo(5);assertThat(row.getPhamVi()).isEqualTo("semester:2");assertThat(row.getAction()).isEqualTo("round.inputs-updated");
        assertThat(row.getBeforeData()).isNull();assertThat(row.getAfterData()).isEqualTo("{\"inputRevision\":2}");assertThat(row.getOccurredAt()).isEqualTo(now);assertThat(row.getCorrelationId()).isEqualTo(correlation);
    }
    @Test void serializationFailureNeverPersistsPartialAudit() throws Exception {
        var em=mock(EntityManager.class);var json=mock(ObjectMapper.class);when(json.writeValueAsString(any())).thenThrow(new com.fasterxml.jackson.core.JsonProcessingException("synthetic"){});
        var writer=new NhatKyHocBongWriter(em,json);
        assertThatThrownBy(()->writer.ghi(new NhatKyHocBongWriter.SuKien(3,4L,"rule_version",5,"HOC_BONG","rule.created",null,Map.of(),OffsetDateTime.now(),UUID.randomUUID()))).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(em);
    }
}
