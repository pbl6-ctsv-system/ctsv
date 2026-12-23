package pbl6.ctsv.mghp.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.authz.MghpActors;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvaluationUseCases {

    private final MghpActors access;

    private final EvaluationService service;

    private final TransactionTemplate transactions;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public EvaluationUseCases(MghpActors access, EvaluationService service, PlatformTransactionManager manager,
            pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {

        this.access = access;
        this.service = service;
        this.transactions = new TransactionTemplate(manager);
        this.training = training;
    }

    public ApplicationDetail read(AuthAccess.Principal principal, String id) {
        return transactions.execute(s -> {
            actor(principal);
            return service.read(id(id, "id"));
        });
    }

    public ApplicationDetail create(AuthAccess.Principal principal, JsonNode b) {
        return transactions.execute(s -> {
            if (!b.hasNonNull("processId") || b.hasNonNull("trainingResolution")) training.openRead();
            return service.create(actor(principal), b);
        });
    }

    public ApplicationDetail update(AuthAccess.Principal principal, String id, JsonNode b, String ifMatch) {
        boolean sis = transactions.execute(s -> { actor(principal); return service.hasSisSource(id(id, "id")); });
        return transactions.execute(s -> {
            if (sis || !b.hasNonNull("processId") || b.hasNonNull("trainingResolution")) training.openRead();
            return service.update(actor(principal), id(id, "id"), b, ifMatch);
        });
    }

    public ApplicationDetail confirm(AuthAccess.Principal principal, String id, String reason, String ifMatch) {
        boolean sis = transactions.execute(s -> { actor(principal); return service.hasSisSource(id(id, "id")); });
        return transactions.execute(s -> {
            if (sis) training.openRead();
            return service.confirm(actor(principal), id(id, "id"), reason, ifMatch);
        });
    }

    public ApplicationDetail revision(AuthAccess.Principal principal, String id, String reason, String ifMatch) {
        boolean sis = transactions.execute(s -> { actor(principal); return service.hasSisSource(id(id, "id")); });
        return transactions.execute(s -> {
            if (sis) training.openRead();
            return service.revision(actor(principal), id(id, "id"), reason, ifMatch);
        });
    }

    private FoundationAccess.Identity actor(AuthAccess.Principal principal) {
        return access.management(principal);
    }

}
