package pbl6.ctsv.mghp.service.publication;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = { "ctsv.mghp.applications.enabled", "ctsv.mghp.publication.worker.enabled" },
        havingValue = "true")
public class PublicationScheduler {

    public final PublicationWorker worker;

    public PublicationScheduler(PublicationWorker worker) {
        this.worker = worker;
    }

    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT15S")
    public void tick() {
        worker.tick();
    }

}
