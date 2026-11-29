package pbl6.ctsv.mghp.application;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
@Component @EnableScheduling
@ConditionalOnProperty(name={"ctsv.mghp.applications.enabled","ctsv.mghp.publication.worker.enabled"},havingValue="true")
class PublicationScheduler {
 final PublicationWorker worker;
 PublicationScheduler(PublicationWorker worker){this.worker=worker;}
 @Scheduled(initialDelayString="PT10S",fixedDelayString="PT15S") void tick(){worker.tick();}
}
