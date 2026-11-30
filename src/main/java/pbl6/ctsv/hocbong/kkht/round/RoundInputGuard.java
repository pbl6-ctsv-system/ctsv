package pbl6.ctsv.hocbong.kkht.round;

/** Future run/finalization consumers enforce current in-progress/final states in the caller
 * transaction. Historical use alone must not block replacing inputs before finalization.
 * No engine exists today: no synthetic provider/state is registered.
 */
public interface RoundInputGuard {
    void requireEditable(long roundId);
}
