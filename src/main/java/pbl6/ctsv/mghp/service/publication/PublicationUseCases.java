package pbl6.ctsv.mghp.service.publication;

import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.authz.MghpActors;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationUseCases {

    private final MghpActors access;

    private final PublicationReads reads;

    private final TransactionTemplate transactions;

    public PublicationUseCases(MghpActors access, PublicationReads reads, PlatformTransactionManager manager) {

        this.access = access;

        this.reads = reads;
        this.transactions = new TransactionTemplate(manager);
    }

    public Object list(AuthAccess.Principal p, String semesterId, String rawRoundId, String state, String rawPage,
            String rawSize) {
        return transactions.execute(s -> {
            access.management(p);
            return reads.list(id(semesterId, "semesterId"), rawRoundId == null ? null : id(rawRoundId, "roundId"),
                    Objects.toString(state, "all"), page(rawPage, "page", 0, 0, Integer.MAX_VALUE),
                    page(rawSize, "size", 20, 1, 100));
        });
    }

    public ApplicationDetail context(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> {
            access.management(p);
            return reads.context(id(id, "id"));
        });
    }

    public Object results(AuthAccess.Principal p, String semesterId, String rawRoundId, String operation,
            String policyCode, String rawPage, String rawSize) {
        return transactions.execute(s -> {
            access.management(p);
            return reads.published(id(semesterId, "semesterId"), rawRoundId == null ? null : id(rawRoundId, "roundId"),
                    Objects.toString(operation, "all"), policyCode, page(rawPage, "page", 0, 0, Integer.MAX_VALUE),
                    page(rawSize, "size", 20, 1, 100));
        });
    }

}
