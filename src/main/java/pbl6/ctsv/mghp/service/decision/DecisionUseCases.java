package pbl6.ctsv.mghp.service.decision;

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

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionUseCases {

    private final MghpActors access;

    private final DecisionService service;

    private final DecisionReads reads;

    private final TransactionTemplate transactions;

    public DecisionUseCases(MghpActors access, DecisionService service, DecisionReads reads,
            PlatformTransactionManager manager) {

        this.access = access;
        this.service = service;
        this.reads = reads;
        this.transactions = new TransactionTemplate(manager);
    }

    public DecisionService.Result create(AuthAccess.Principal principal, JsonNode body) {
        return transactions.execute(s -> service.create(actor(principal), body));
    }

    public ApplicationDetail list(AuthAccess.Principal principal, String rawRoundId, String rawPage, String rawSize) {
        return transactions.execute(s -> {
            actor(principal);
            return reads.list(rawRoundId == null ? null : id(rawRoundId, "roundId"), page(rawPage), size(rawSize));
        });
    }

    public ApplicationDetail root(AuthAccess.Principal principal, String id) {
        return transactions.execute(s -> {
            actor(principal);
            return reads.root(id(id, "id"));
        });
    }

    public ApplicationDetail history(AuthAccess.Principal principal, String id, String rawPage, String rawSize) {
        return transactions.execute(s -> {
            actor(principal);
            return reads.history(id(id, "id"), page(rawPage), size(rawSize));
        });
    }

    public ApplicationDetail read(AuthAccess.Principal principal, String id) {
        return transactions.execute(s -> {
            actor(principal);
            return reads.version(id(id, "id"));
        });
    }

    public ApplicationDetail children(AuthAccess.Principal principal, String id, String part, String rawPage,
            String rawSize) {
        return transactions.execute(s -> {
            actor(principal);
            return reads.children(id(id, "id"), part.equals("ung-vien"), page(rawPage), size(rawSize));
        });
    }

    public DecisionService.Result meeting(AuthAccess.Principal principal, String id, JsonNode body, String ifMatch) {
        return transactions.execute(s -> service.meeting(actor(principal), id(id, "id"), body, ifMatch));
    }

    public ApplicationDetail confirm(AuthAccess.Principal principal, String id, JsonNode body, String ifMatch) {
        return transactions.execute(s -> service.confirm(actor(principal), id(id, "id"), body, ifMatch));
    }

    public FoundationAccess.Identity actor(AuthAccess.Principal principal) {
        return access.management(principal);
    }

    public int page(String rawPage) {
        return IntakeRules.page(rawPage, "page", 0, 0, Integer.MAX_VALUE);
    }

    public int size(String rawSize) {
        return IntakeRules.page(rawSize, "size", 20, 1, 100);
    }

}
