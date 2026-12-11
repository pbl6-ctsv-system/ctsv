package pbl6.ctsv.hocbong.api;

import java.util.Optional;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;

/** Implemented by a real document/application consumer when its FK exists.
 * Empty means unbound; false means bound but denied, including to the uploader.
 * Invoked in the caller's SQL transaction, never from client-supplied callbacks. */
public interface TepHocBongReference {
 Optional<Boolean> canRead(long fileId,Actor actor);
}
