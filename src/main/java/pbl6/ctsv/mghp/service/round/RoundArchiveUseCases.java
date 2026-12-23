package pbl6.ctsv.mghp.service.round;

import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.service.authz.MghpActors;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class RoundArchiveUseCases {

    private final MghpActors access;

    private final TransactionTemplate transactions;

    public RoundArchiveUseCases(MghpActors access, PlatformTransactionManager manager) {

        this.access = access;
        this.transactions = new TransactionTemplate(manager);
        transactions.setReadOnly(true);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transactions.setTimeout(20);
    }

    public Object read(AuthAccess.Principal principal, Supplier<Object> work) {
        return transactions.execute(s -> {
            access.management(principal);
            return work.get();
        });
    }

}
