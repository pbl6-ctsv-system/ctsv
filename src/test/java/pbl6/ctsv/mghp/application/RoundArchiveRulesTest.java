package pbl6.ctsv.mghp.application;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.round.RoundArchiveRepository;
import pbl6.ctsv.mghp.service.round.RoundArchiveReads;


import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
class RoundArchiveRulesTest {
 @Test void distinctSourceEventsAtTheSameInstantMustBothSurvive(){
  var events=new ArrayList<Map<String,Object>>();var at=Instant.parse("2026-11-27T12:00:00Z");
  RoundArchiveReads.add(events,"signed:1","signing","DOCUMENT_SIGNED",at,"1","BB",false);
  RoundArchiveReads.add(events,"signed:2","signing","DOCUMENT_SIGNED",at,"1","QD",false);
  assertThat(events).hasSize(2);
 }
 @Test void roundMarkerAndAuditRepresentOneCompletionWithTheRecordedActor(){
  var events=new ArrayList<Map<String,Object>>();
  RoundArchiveReads.add(events,"audit:1","round","ROUND_COMPLETE","2026-11-27T12:00:00.150Z","7","Audit reason",false);
  RoundArchiveReads.add(events,"completed","publication","ROUND_COMPLETE","2026-11-27T12:00:00.100Z",null,null,false);
  assertThat(events).hasSize(1);assertThat(events.getFirst().get("actualAt")).isEqualTo("2026-11-27T12:00:00.100Z");assertThat(events.getFirst().get("actorUserId")).isEqualTo("7");assertThat(events.getFirst().get("category")).isEqualTo("publication");
 }
 @Test void legacyAuditWithoutTimestampDoesNotInventAReceivingStart(){
  var repository=new RoundArchiveRepository(null){
   @Override public List<Map<String,Object>> audits(long round){return List.of(IntakeMapping.map("id",1L,"action","ROUND_OPEN","actualAt",null,"actorUserId",7L));}
  };
  var reads=new RoundArchiveReads(null,repository,null,null,null,null,null,null,null,null);
  var round=new HashMap<String,Object>();round.put("id",1L);round.put("opensAt","2026-11-01T00:00:00Z");
  var events=reads.events(round,List.of(),List.of());assertThat(events).hasSize(1);assertThat(events.getFirst().get("actualAt")).isNull();assertThat(events.getFirst().get("derived")).isEqualTo(false);
 }
}
