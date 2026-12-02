package pbl6.ctsv.hocbong.kkht.xet.dto;
import java.time.OffsetDateTime;
import java.util.*;
public final class LanXetDtos {
 public record Lenh(UUID requestId,String contextRevision,String fundRevision) {}
 public record NguCanh(String roundEtag,String contextRevision,String fundRevision,boolean canStart,List<String> blockingReasons,String activeRunId,String latestRunId){public NguCanh{blockingReasons=List.copyOf(blockingReasons);}}
 public record XacNhan(String id,String roundId,UUID requestId,String status,String statusUrl) {}
 public record DaNhan(XacNhan body,boolean replayed) {}
 public record TienDo(int processed,int total) {}
 public record Loi(String code,String message,boolean retryable) {}
 public record CanCu(int inputRevision,String scopeVersionId,String contextRevision,String sourceRevision,String fundRevision,String pipelineVersion) {}
 public record ChiTiet(String id,String roundId,UUID requestId,int runNumber,String status,String phase,int attempt,TienDo progress,
  OffsetDateTime requestedAt,OffsetDateTime startedAt,OffsetDateTime updatedAt,OffsetDateTime completedAt,Loi error,boolean resultAvailable,int nextPollAfterSeconds,CanCu context) {}
 public record Trang(List<ChiTiet> items,int page,int size,long totalElements){public Trang{items=List.copyOf(items);}}
 private LanXetDtos() {}
}
