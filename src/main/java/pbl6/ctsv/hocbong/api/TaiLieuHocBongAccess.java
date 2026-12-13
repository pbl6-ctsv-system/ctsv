package pbl6.ctsv.hocbong.api;

import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.Phien;

/** Used by the future submission use case in its existing transaction. This does not confirm
 * Council results, grant awards, freeze groups or start signing. No HTTP freeze endpoint. */
public interface TaiLieuHocBongAccess {
 Phien khoa(long roundId,long runId,long documentId,long versionId,String sha256,String etag,Actor actor);
}
