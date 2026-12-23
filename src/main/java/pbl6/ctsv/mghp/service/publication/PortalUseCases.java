package pbl6.ctsv.mghp.service.publication;

import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.authz.MghpActors;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PortalUseCases {

    private final MghpActors access;

    private final PortalReads reads;

    private final TransactionTemplate transactions;

    public PortalUseCases(MghpActors access, PortalReads reads, PlatformTransactionManager manager) {

        this.access = access;
        this.reads = reads;
        this.transactions = new TransactionTemplate(manager);
    }

    public Map<String, Object> profile(AuthAccess.Principal principal) {
        return transactions.execute(s -> reads.profile(student(principal)));
    }

    public List<Map<String, Object>> results(AuthAccess.Principal principal, String semester) {
        return transactions.execute(s -> reads.results(student(principal), semester));
    }

    public long student(AuthAccess.Principal principal) {
        var actor = access.actor(principal);
        if (actor.studentId() == null)
            throw IntakeProblem.conflict("IDENTITY_MAPPING_REQUIRED");
        return actor.studentId();
    }

}
