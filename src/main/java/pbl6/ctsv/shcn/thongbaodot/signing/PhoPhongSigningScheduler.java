package pbl6.ctsv.shcn.thongbaodot.signing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.function.LongConsumer;

@ConditionalOnProperty(name = "ctsv.shcn.signing.enabled", havingValue = "true")
public final class PhoPhongSigningScheduler {
    private final PhoPhongSigningWorker worker;
    private final LongConsumer dispatch;

    public PhoPhongSigningScheduler(PhoPhongSigningWorker worker, LongConsumer dispatch) {
        this.worker = worker;
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelayString = "PT3S")
    public void tick() {
        worker.tick(dispatch);
    }
}
