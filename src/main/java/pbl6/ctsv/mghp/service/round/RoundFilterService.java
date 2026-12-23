package pbl6.ctsv.mghp.service.round;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.dto.round.RoundFilterModels;
import pbl6.ctsv.mghp.repository.round.RoundFilterRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class RoundFilterService {

    private final MghpActors access;

    private final MghpAuthorization permissions;

    private final RoundFilterRepository repository;

    private final TransactionTemplate transactions;

    public RoundFilterService(MghpActors access, MghpAuthorization permissions, RoundFilterRepository repository,
            PlatformTransactionManager manager) {
        this.access = access;
        this.permissions = permissions;
        this.repository = repository;
        this.transactions = new TransactionTemplate(manager);
    }

    public RoundFilterModels.Page read(AuthAccess.Principal principal, String scope, int page, int size) {
        return transactions.execute(status -> {
            var actor = access.actor(principal);
            long user = actor.userId();
            boolean management = access.isManagement();
            if (!management && !"rounds".equals(scope))
                throw new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
            boolean publishedReportsOnly = false;
            boolean allSigningDocuments = false;
            if ("reports".equals(scope)) {
                if (!permissions.canManagement(user, "mghp.report.read")) {
                    permissions.requireManagement(user, "mghp.report.summary");
                    publishedReportsOnly = true;
                }
            }
            else if ("signing".equals(scope)) {
                permissions.requireManagement(user, "mghp.signing.read");
                allSigningDocuments = permissions.canManagement(user, "mghp.signing.all.read");
            }
            else if (management) {
                permissions.requireManagement(user, "mghp.round.read");
            }
            return repository.findVisibleRounds(user, management, scope, publishedReportsOnly, allSigningDocuments,
                    page, size);
        });
    }

}
