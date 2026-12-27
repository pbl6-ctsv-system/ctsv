package pbl6.ctsv.hocbong.api;

import java.util.Optional;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;

/** Implemented by a real document/application consumer when its FK exists.
 * Empty means unbound; false means bound but denied, including to the uploader.
 * Invoked in the caller's SQL transaction, never from client-supplied callbacks. */
public interface TepHocBongReference {
 Optional<Boolean> canRead(long fileId,Actor actor);
 /** Only an evidence consumer can establish a submission binding. Every other consumer retains veto rights. */
 interface Evidence extends TepHocBongReference {}
 default java.util.Map<Long,Boolean> canReadBatch(java.util.Set<Long> ids,Actor actor){
  var result=new java.util.HashMap<Long,Boolean>();
  for(long id:ids)canRead(id,actor).ifPresent(allowed->result.put(id,allowed));
  return result;
 }
}
