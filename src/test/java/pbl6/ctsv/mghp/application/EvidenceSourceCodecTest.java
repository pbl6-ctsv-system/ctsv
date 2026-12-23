package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.evidence.EvidenceSourceCodec;
import static org.junit.jupiter.api.Assertions.*;


class EvidenceSourceCodecTest {
 @Test void canonicalObjectKeysButPreservesArrayOrderAndProtocolDomain()throws Exception {
  var c=new EvidenceSourceCodec(new ObjectMapper());
  assertEquals(c.hash(Map.of("b",2,"a",1)),c.hash(Map.of("a",1,"b",2)));
  assertNotEquals(c.hash(List.of(1,2)),c.hash(List.of(2,1)));
  assertNotEquals(c.hash(Map.of("version",1)),c.hash(Map.of("version",2)));
  assertThrows(IntakeProblem.class,()->c.verify("{}","0".repeat(64)));
 }
}
