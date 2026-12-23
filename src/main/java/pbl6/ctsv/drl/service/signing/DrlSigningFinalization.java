package pbl6.ctsv.drl.service.signing;

import java.util.function.Function;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion.Snapshot;

/** The other PDF can advance while the output is being stored. Re-read outside SQL, never re-sign. */
record DrlSigningFinalization(DrlSigningCompanion companion, TransactionTemplate tx) {
    <T> T commit(long id, Function<Snapshot, T> write) {
        for (int pass = 0; pass < 2; pass++) {
            Snapshot current;
            try {
                current = companion.verify(id);
            } catch (RuntimeException unverifiable) {
                break;
            }
            try {
                return tx.execute(status -> write.apply(current));
            } catch (DrlSigningCompanion.Changed concurrentSignature) {
                // Another signature changed the current file between read and lock.
            }
        }
        return tx.execute(status -> write.apply(null));
    }
}
