package pbl6.ctsv.hocbong.api;

import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;

/** Caller authorizes/locks its root and checks ETag first, flushes JPA when needed,
 * then validates the file and writes its real FK in this same transaction. */
public interface TepHocBongAccess {
 record Tep(String id,String fileName,String contentType,String size,String sha256,String state){}
 Tep requireBindable(Actor actor,long fileId,String expectedHash);
 /** Document consumer has its own canonical permission; never substitutes round.manage. */
 default Tep requireBindableForDecision(Actor actor,long fileId,String expectedHash){throw new IllegalStateException("Decision file binding is not configured");}
 default Tep requireBindableForStudent(Actor actor,long fileId,String expectedHash){throw new IllegalStateException("Student file binding is not configured");}
 /** IDs come from the already authorized submission, never from the request body. */
 default java.util.Map<Long,Tep> describeEvidence(Actor actor,java.util.Set<Long> ids,boolean management){
  throw new IllegalStateException("Evidence metadata is not configured");
 }
 default Tep describeForStudent(Actor actor,long fileId){throw new IllegalStateException("Student file reading is not configured");}
 default Tep describeForSponsoredRecord(Actor actor,long fileId){throw new IllegalStateException("Sponsored record file reading is not configured");}
}
