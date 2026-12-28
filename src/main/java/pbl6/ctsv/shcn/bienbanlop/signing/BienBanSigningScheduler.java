package pbl6.ctsv.shcn.bienbanlop.signing;

import java.util.function.LongConsumer;
import org.springframework.scheduling.annotation.Scheduled;

public final class BienBanSigningScheduler {
    private final BienBanSigningWorker worker;
    private final LongConsumer dispatch;

    public BienBanSigningScheduler(BienBanSigningWorker worker, LongConsumer dispatch) {
        this.worker = worker;
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelayString = "${ctsv.shcn.signing.worker-delay-ms:10000}")
    public void tick() {
        worker.tick(dispatch);
    }
}
