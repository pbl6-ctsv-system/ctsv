package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Component;
/** Versioned canonical codec. Never used to rewrite an old v1 close marker. */
@Component
final class EvidenceSourceCodec {
 final ObjectMapper json;
 EvidenceSourceCodec(ObjectMapper json){this.json=json;}
 String encode(Object value){try{return json.writeValueAsString(sorted(json.valueToTree(value)));}catch(java.io.IOException e){throw new IllegalStateException(e);}}
 String hash(Object value){return digest("MGHP:EVIDENCE:2\n"+encode(value));}
 String tag(String kind,Object value){return "\""+digest(kind+"\n"+encode(value))+"\"";}
 JsonNode verify(String payload,String hash){try{var n=json.readTree(payload);if(!hash(n).equals(hash))throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");return n;}catch(java.io.IOException e){throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");}}
 private JsonNode sorted(JsonNode n){
  if(n.isObject()){var o=json.createObjectNode();var keys=new TreeSet<String>();n.fieldNames().forEachRemaining(keys::add);for(var k:keys)o.set(k,sorted(n.get(k)));return o;}
  if(n.isArray()){var a=json.createArrayNode();n.forEach(v->a.add(sorted(v)));return a;}return n;
 }
 private static String digest(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
