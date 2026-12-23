package pbl6.ctsv.mghp.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.authz.MghpActors;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BenefitUseCases {

    private final MghpActors access;

    private final BenefitService service;

    private final TransactionTemplate transactions;

    public BenefitUseCases(MghpActors access, BenefitService service, PlatformTransactionManager manager) {

        this.access = access;
        this.service = service;
        this.transactions = new TransactionTemplate(manager);
    }

    public ApplicationDetail read(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> service.read(access.actor(p), access.isManagement(), id(id, "id")));
    }

    public Object list(AuthAccess.Principal p, String semesterId, String policyCode, String rawPage, String rawSize) {
        return transactions.execute(s -> {
            access.management(p);
            return service.review(id(semesterId, "semesterId"), policyCode,
                    page(rawPage, "page", 0, 0, Integer.MAX_VALUE), page(rawSize, "size", 20, 1, 100));
        });
    }

    public Object mine(AuthAccess.Principal principal, int p, int size) {
        return transactions.execute(s -> {
            var actor = access.actor(principal);
            if (actor.studentId() == null)
                throw new IntakeProblem(403, "FORBIDDEN", "student");
            return service.mine(actor.studentId(), p, size);
        });
    }

    public Object reviewContext(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> {
            access.management(p);
            return service.reviewContext(id(id, "id"));
        });
    }

    public ApplicationDetail observe(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> service.observe(access.management(p), id(id, "id"), b, ifMatch));
    }

    public ApplicationDetail update(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> service.requestUpdate(access.management(p), id(id, "id"), b, ifMatch));
    }

}
