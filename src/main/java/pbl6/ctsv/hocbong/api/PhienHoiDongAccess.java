package pbl6.ctsv.hocbong.api;
/** Internal immutable Council dataset context for exact PDF creation; no network or current-source lookup. */
public interface PhienHoiDongAccess {
 record CanCu(long id,long roundId,long runId,long scopeId,String datasetHash,String etag){}
 CanCu canCu(long round,long run,long revision);
}
