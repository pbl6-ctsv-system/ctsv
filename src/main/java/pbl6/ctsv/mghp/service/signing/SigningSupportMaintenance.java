package pbl6.ctsv.mghp.service.signing;

import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class SigningSupportMaintenance {

    public final SigningSupportJournal journal;

    public SigningSupportMaintenance(SigningSupportJournal journal) {
        this.journal = journal;
    }

    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "PT30S")
    public void reconcileEvidence() {
        try {
            journal.replay();
        }
        catch (RuntimeException e) {
            LoggerFactory.getLogger(getClass())
                .warn("Signing support evidence scan deferred ({})", e.getClass().getSimpleName());
        }
    }

}
