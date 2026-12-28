package pbl6.ctsv.shcn.baocaokhoa.signing;

import java.util.function.LongConsumer;
import org.springframework.scheduling.annotation.Scheduled;

public final class BaoCaoKhoaSigningScheduler {
    private final BaoCaoKhoaSigningWorker worker;
    private final LongConsumer dispatch;

    public BaoCaoKhoaSigningScheduler(BaoCaoKhoaSigningWorker worker, LongConsumer dispatch) {
        this.worker = worker;
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelayString = "${ctsv.shcn.signing.worker-delay-ms:10000}")
    public void tick() {
        worker.tick(dispatch);
    }
}
