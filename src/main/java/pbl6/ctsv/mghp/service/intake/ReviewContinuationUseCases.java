package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReviewContinuationUseCases {

    private final MghpActors access;

    private final ReviewContinuationService continuation;

    private final TransactionTemplate transactions;

    public ReviewContinuationUseCases(MghpActors access, ReviewContinuationService continuation,
            PlatformTransactionManager manager) {

        this.access = access;
        this.continuation = continuation;
        this.transactions = new TransactionTemplate(manager);
    }

    public ApplicationDetail eligible(AuthAccess.Principal principal, String round, String rawQuery, String rawPolicy,
            String rawPage, String rawSize) {
        return transactions.execute(s -> {
            actor(principal);
            return continuation.eligible(id(round, "round"), textQuery(rawQuery, "q", 128),
                    textQuery(rawPolicy, "policyCode", 128), page(rawPage), size(rawSize));
        });
    }

    public ReviewContinuationService.Accepted receive(AuthAccess.Principal principal, String round, JsonNode body,
            String ifMatch) {
        return transactions.execute(s -> continuation.receive(actor(principal), id(round, "round"), body, ifMatch));
    }

    public ApplicationDetail history(AuthAccess.Principal principal, String root) {
        return transactions.execute(s -> continuation.history(access.actor(principal), id(root, "root")));
    }

    public FoundationAccess.Identity actor(AuthAccess.Principal principal) {
        var identity = access.management(principal);
        return new FoundationAccess.Identity(identity.userId(), null, identity.principal());
    }

    public String textQuery(String value, String key, int max) {
        if (value != null && value.length() > max)
            throw invalid(key);
        return value;
    }

    public int page(String rawPage) {
        return IntakeRules.page(rawPage, "page", 0, 0, Integer.MAX_VALUE);
    }

    public int size(String rawSize) {
        return IntakeRules.page(rawSize, "size", 20, 1, 100);
    }

}
