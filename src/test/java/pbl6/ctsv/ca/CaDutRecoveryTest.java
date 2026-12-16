package pbl6.ctsv.ca;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shared.ca.*;
import static org.assertj.core.api.Assertions.*;

/** PP03-CA: actual HTTP loopback parser matching the inspected CA schema/REAL envelopes. */
class CaDutRecoveryTest {
 static final UUID DOC=UUID.randomUUID(),SIGNATURE=UUID.randomUUID();
 String metadata(UUID doc){return "{\"id\":\""+doc+"\",\"is_signed\":true,\"file_hash\":\""+"a".repeat(64)+"\",\"signed_file_hash\":\""+"b".repeat(64)+"\"}";}
 String summary(UUID doc){return "{\"success\":true,\"document_id\":\""+doc+"\",\"count\":1,\"data\":[{\"id\":\""+SIGNATURE+"\",\"signer_email\":\"staff.c@dut.udn.vn\",\"signer_name\":\"Synthetic CA signer\",\"signer_cert_serial\":\"65\",\"page_number\":2,\"signed_at\":\"2026-12-10T03:00:00Z\",\"status\":\"valid\"}]}";}
 @Test void readsKnownDocumentAndSummaryWithoutPostingSign()throws Exception{try(var s=new CaHttpStub()){
  s.handler=r->r.path().endsWith("token/")?CaHttpStub.token():CaHttpStub.Reply.json(200,r.path().endsWith("signatures/")?summary(DOC):metadata(DOC));
  var recovery=s.client().recover(DOC);assertThat(recovery.document()).isEqualTo(DOC);assertThat(recovery.fileHash()).isEqualTo("a".repeat(64));assertThat(recovery.signedHash()).isEqualTo("b".repeat(64));assertThat(recovery.signatures()).hasSize(1);assertThat(recovery.signatures().getFirst().page()).isEqualTo(2);
  assertThat(s.requests.stream().filter(r->!r.path().endsWith("token/")).map(CaHttpStub.Request::method)).containsExactly("GET","GET");
 }}
 @Test void mismatchedDocumentNeverAdoptsAnotherUsersSignature()throws Exception{try(var s=new CaHttpStub()){
  s.handler=r->r.path().endsWith("token/")?CaHttpStub.token():CaHttpStub.Reply.json(200,r.path().endsWith("signatures/")?summary(UUID.randomUUID()):metadata(DOC));assertThatThrownBy(()->s.client().recover(DOC)).hasMessageContaining("CA_RECEIPT_MISMATCH");
 }}
 @Test void realProviderMayLeaveX509SummarySerialEmpty()throws Exception{try(var s=new CaHttpStub()){
  s.handler=r->r.path().endsWith("token/")?CaHttpStub.token():CaHttpStub.Reply.json(200,r.path().endsWith("signatures/")?summary(DOC).replace("\"signer_cert_serial\":\"65\"","\"signer_cert_serial\":\"\""):metadata(DOC));assertThat(s.client().recover(DOC).signatures().getFirst().serial()).isEmpty();
 }}
 @Test void unsignedDocumentAndMalformedSummaryRemainUnresolved()throws Exception{try(var s=new CaHttpStub()){
  s.handler=r->r.path().endsWith("token/")?CaHttpStub.token():CaHttpStub.Reply.json(200,metadata(DOC).replace("true","false"));assertThatThrownBy(()->s.client().recover(DOC)).hasMessageContaining("CA_RECONCILIATION_REQUIRED");
  s.handler=r->r.path().endsWith("token/")?CaHttpStub.token():CaHttpStub.Reply.json(200,r.path().endsWith("signatures/")?summary(DOC).replace("\"count\":1","\"count\":2"):metadata(DOC));assertThatThrownBy(()->s.client().recover(DOC)).hasMessageContaining("CA_SCHEMA_INVALID");
 }}
}
