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
    public record NhomKey(long cohortId,long groupId) {}
    default Set<NhomKey> cacNhomKhoaNganhDaXetNgoaiDot(long period,Long currentRound){
        throw new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public record GroupKey(long nationalMajorId,long programId) {}
    /** Configured-group availability depends on programme identity, including groups without a national major. */
    default Set<Long> cacChuongTrinhDaXetHocKyFoundationNgoaiDot(long period,Long currentRound){
        throw new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public record Proof(long dotXetId,long runId,long phienPhamViId,int inputRevision,OffsetDateTime completedAt) {
        public boolean matches(long dotXet,long phamVi,int revision) {
            return dotXetId==dotXet&&phienPhamViId==phamVi&&runId>0&&revision>0&&inputRevision==revision&&completedAt!=null;
        }
    }
    Optional<Proof> lanHoanTatMoiNhat(long dotXetId);
    /** Only groups in effective, fully completed runs, never superseded draft selections. */
    Set<GroupKey> cacNhomDaXet(long hocKyId);
    /** Canonical Foundation semester domain; never pass its ID to the legacy method above. */
    default Set<GroupKey> cacNhomDaXetHocKyFoundation(long hocKyFoundationId){
        throw new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    /** Exclude only the current round's proof, retaining all other owners' completed groups. */
    default Set<GroupKey> cacNhomDaXetHocKyFoundationNgoaiDot(long period,Long currentRound){
        if(currentRound==null)return cacNhomDaXetHocKyFoundation(period);
        throw new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
}
