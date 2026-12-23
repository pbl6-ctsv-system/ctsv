package pbl6.ctsv.mghp.service.signing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = { "ctsv.mghp.signing.enabled", "ctsv.mghp.signing.worker.enabled" }, havingValue = "true")
public class SigningScheduler {

    public final SigningWorker worker;

    public SigningScheduler(SigningWorker worker) {
        this.worker = worker;
    }

    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT30S")
    public void tick() {
        worker.tick();
    }

}
