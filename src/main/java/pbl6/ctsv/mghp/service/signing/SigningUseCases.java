package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.round.RoundSearch;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.id;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningUseCases {

    private final SigningDocuments documents;

    private final SigningService signing;

    private final SigningAuthorizations authorities;

    private final TransactionTemplate transactions;

    public SigningUseCases(SigningDocuments documents, SigningService signing, SigningAuthorizations authorities,
            PlatformTransactionManager manager) {

        this.documents = documents;
        this.signing = signing;
        this.authorities = authorities;
        this.transactions = new TransactionTemplate(manager);
    }

    public ApplicationDetail minutes(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> documents.bind(p, true, id(id, "id"), b, ifMatch));
    }

    public ApplicationDetail decision(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> documents.bind(p, false, id(id, "id"), b, ifMatch));
    }

    public ApplicationDetail read(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> documents.read(p, id(id, "id")));
    }

    public SigningService.Created prepare(AuthAccess.Principal p, String id, JsonNode b) {
        return transactions.execute(s -> signing.prepare(p, id(id, "id"), b));
    }

    public ApplicationDetail request(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> signing.read(p, id(id, "id")));
    }

    public ApplicationDetail reconcile(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> signing.reconcile(p, id(id, "id"), b, ifMatch));
    }

    public ApplicationDetail list(AuthAccess.Principal p, String status, String mine, int page, int size, String view,
            RoundSearch filter) {
        return transactions.execute(s -> signing.list(p, status, Boolean.parseBoolean(mine), page, size, view, filter));
    }

    public ApplicationDetail authorities(AuthAccess.Principal p, String id) {
        return transactions.execute(s -> authorities.list(p, id(id, "id")));
    }

    public ApplicationDetail authority(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> authorities.add(p, id(id, "id"), b, ifMatch));
    }

    public ApplicationDetail revoke(AuthAccess.Principal p, String id, JsonNode b, String ifMatch) {
        return transactions.execute(s -> authorities.revoke(p, id(id, "id"), b, ifMatch));
    }

}
