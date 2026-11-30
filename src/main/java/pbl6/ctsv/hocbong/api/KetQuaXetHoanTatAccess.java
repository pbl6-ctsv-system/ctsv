package pbl6.ctsv.hocbong.api;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;

/** T06.2 must supply the latest effective full-pipeline run, excluding newer unfinished runs.
 * Both methods execute in the caller transaction and protect run/history reads until commit.
 * All assessment writers must use the ctsv.hocbong.kkht.rounds transaction applock (or equivalent
 * documented SQL fencing), not an eventually consistent/read-committed cache.
 */
public interface KetQuaXetHoanTatAccess {
    public record GroupKey(long nationalMajorId,long programId) {}
    public record Proof(long dotXetId,long runId,long phienPhamViId,int inputRevision,OffsetDateTime completedAt) {
        public boolean matches(long dotXet,long phamVi,int revision) {
            return dotXetId==dotXet&&phienPhamViId==phamVi&&runId>0&&revision>0&&inputRevision==revision&&completedAt!=null;
        }
    }
    Optional<Proof> lanHoanTatMoiNhat(long dotXetId);
    /** Only groups in effective, fully completed runs, never superseded draft selections. */
    Set<GroupKey> cacNhomDaXet(long hocKyId);
}
