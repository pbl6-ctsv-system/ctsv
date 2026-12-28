package pbl6.ctsv.shcn.lichhop.service;

import java.util.concurrent.Executor;
import org.slf4j.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.service.LichHopService.Job;

public final class LichHopAsyncRunner {
    private static final Logger LOG = LoggerFactory.getLogger(LichHopAsyncRunner.class);
    private final LichHopService service;
    private final Executor executor;
    private final int cleanupAttempts;

    public LichHopAsyncRunner(LichHopService service, Executor executor,
            LichHopSchedulingProperties properties) {
        this.service = service;
        this.executor = executor;
        cleanupAttempts = properties.getMaxAttempts();
    }

    public void submit(Job job) {
        executor.execute(() -> run(job));
    }

    public void run(Job job) {
        try {
            service.process(job);
        } catch (RuntimeException failure) {
            LOG.warn("SHCN scheduling request {} failed; attempting durable error cleanup", job.request());
            String reason = failure instanceof LichHopFailure denied && denied.status() == 403
                    ? "Quyền xếp lịch đã thay đổi hoặc bị thu hồi. Kiểm tra lại quyền và đọc trạng thái lịch trước khi chạy lại."
                    : "Sự cố dữ liệu hoặc hạ tầng khi xếp lịch. Kiểm tra nguồn TKB/phòng và chạy lại các lớp lỗi.";
            for (int attempt = 0; attempt < cleanupAttempts; attempt++)
                try {
                    service.fail(job, reason);
                    return;
                } catch (RuntimeException cleanup) {
                    LOG.warn("SHCN scheduling cleanup attempt {} failed; watchdog will retry", attempt + 1);
                }
        }
    }

    @Scheduled(fixedDelayString = "PT30S")
    public void tick() {
        try {
            service.recoverStale();
        } catch (RuntimeException failure) {
            LOG.debug("SHCN scheduling recovery deferred while lock/dependency is unavailable");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        tick();
    }
}
