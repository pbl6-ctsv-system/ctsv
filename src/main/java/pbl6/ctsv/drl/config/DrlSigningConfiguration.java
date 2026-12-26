package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.signing.DrlReconciliationService;
import pbl6.ctsv.drl.service.signing.DrlSigningPort;
import pbl6.ctsv.drl.service.signing.DrlSigningService;
import pbl6.ctsv.drl.service.signing.CaDutDrlSigningAdapter;
import pbl6.ctsv.shared.ca.CaDutClient;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.boot.ApplicationRunner;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled", "ctsv.files.enabled"}, havingValue = "true")
public class DrlSigningConfiguration {
    @Bean
    DrlSigningPort drlSigningPort(ObjectProvider<CaDutClient> clients, Environment environment) {
        String local = System.getenv("LOCALAPPDATA");
        Path fallback = Path.of(local == null ? System.getProperty("user.home") : local, "CTSV", "drl-signing", "receipts");
        var client = clients.getIfAvailable();
        Path directory = client == null ? fallback
                : Path.of(environment.getProperty("ctsv.drl.signing.checkpoint-directory", fallback.toString()));
        return new CaDutDrlSigningAdapter(client, directory, Clock.systemUTC());
    }

    @Bean
    DrlReconciliationService drlReconciliationService(
            JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, ManagedFiles files, DrlSigningPort provider,
            ObjectMapper mapper, pbl6.ctsv.foundation.api.StudentReferenceSource source) {
        return new DrlReconciliationService(
                jdbc, manager, classes, dossiers, authz, files, provider, mapper, Clock.systemUTC(), source);
    }

    @Bean
    ApplicationRunner drlSigningStartup(DrlReconciliationService service, DrlSigningPort provider) {
        return args -> {
            if (!provider.enabled()) return;
            // One-off invocation only after the operator has verified exclusive ownership and stopped the old process.
            if (args.containsOption("drl-confirmed-stopped-attempt")) {
                var ids = args.getOptionValues("drl-confirmed-stopped-attempt");
                if (ids.size() != 1 || !ids.getFirst().matches("[1-9][0-9]{0,18}")) {
                    throw new IllegalArgumentException("Expected one interrupted signing attempt ID");
                }
                service.resumeAfterConfirmedStop(Long.parseLong(ids.getFirst()));
            }
            int pending = service.interruptedCount();
            if (pending > 0) org.slf4j.LoggerFactory.getLogger(DrlSigningConfiguration.class)
                    .warn("ĐRL có {} lượt ký cần kiểm tra tiến trình trước khi phục hồi.", pending);
        };
    }

    @Bean
    DrlSigningService drlSigningService(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
                                        DrlDossierRepository dossiers, DrlSigningLedger ledger, FoundationAuthzPort authz, SigningIdentityPort identities,
                                        ManagedDocuments documents, ManagedFiles files, DrlSigningPort provider,
                                        ObjectMapper mapper, DrlReconciliationService reconciliation) {
        return new DrlSigningService(jdbc, manager, classes, dossiers, ledger, authz, identities, documents, files, provider,
                mapper, Clock.systemUTC(), reconciliation);
    }

}
