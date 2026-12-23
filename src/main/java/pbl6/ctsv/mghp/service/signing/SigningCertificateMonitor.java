package pbl6.ctsv.mghp.service.signing;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

public class SigningCertificateMonitor {

    public final SigningCertificateService certificates;

    public final AtomicBoolean running = new AtomicBoolean();

    public final ExecutorService startup = Executors.newVirtualThreadPerTaskExecutor();

    public SigningCertificateMonitor(SigningCertificateService certificates) {
        this.certificates = certificates;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void started() {
        startup.submit(this::check);
    }

    @Scheduled(initialDelayString = "PT24H", fixedDelayString = "PT24H")
    public void daily() {
        check();
    }

    public void check() {
        if (!running.compareAndSet(false, true))
            return;
        try {
            certificates.checkSystem();
        }
        catch (RuntimeException e) {
            LoggerFactory.getLogger(getClass())
                .warn("Certificate monitoring deferred ({})", e.getClass().getSimpleName());
        }
        finally {
            running.set(false);
        }
    }

    @PreDestroy
    public void close() {
        startup.shutdownNow();
    }

}
