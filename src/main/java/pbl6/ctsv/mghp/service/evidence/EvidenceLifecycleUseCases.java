package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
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
public class EvidenceLifecycleUseCases {

    private final MghpActors access;

    private final EvidenceExistingPaperService existingPaper;

    private final EvidenceObligationService obligations;

    private final EvidenceResponseWriter responses;

    private final EvidenceContextService contexts;

    private final EvidenceRequestService requests;

    private final EvidenceVerificationService verification;

    private final EvidenceDashboard dashboard;

    private final TransactionTemplate transactions;

    public EvidenceLifecycleUseCases(MghpActors access, EvidenceContextService contexts,
            EvidenceRequestService requests, EvidenceResponseWriter responses, EvidenceVerificationService verification,
            EvidenceObligationService obligations, EvidenceExistingPaperService existingPaper,
            EvidenceDashboard dashboard, PlatformTransactionManager manager) {

        this.access = access;
        this.contexts = contexts;
        this.requests = requests;
        this.responses = responses;
        this.verification = verification;
        this.obligations = obligations;
        this.existingPaper = existingPaper;
        this.dashboard = dashboard;
        this.transactions = new TransactionTemplate(manager);
    }

    public Object list(AuthAccess.Principal p, HashMap<String, String> params) {
        return transactions.execute(s -> {
            staff(p);
            return dashboard.list(params);
        });
    }

    public Object options(AuthAccess.Principal p, String search, String rawApplicationId) {
        return transactions.execute(s -> {
            staff(p);
            return dashboard.options(search, rawApplicationId == null ? null : id(rawApplicationId, "applicationId"));
        });
    }

    public Object requestList(AuthAccess.Principal p, HashMap<String, String> params) {
        return transactions.execute(s -> {
            staff(p);
            return dashboard.requests(params);
        });
    }

    public Object own(AuthAccess.Principal p, String rawPage, String rawSize) {
        return transactions.execute(s -> {
            var a = student(p);
            return dashboard.own(a.studentId(), page(rawPage, "page", 0, 0, 1000000),
                    page(rawSize, "size", 20, 1, 100));
        });
    }

    public ApplicationDetail create(AuthAccess.Principal p, String root, JsonNode n, String ifMatch) {
        return transactions.execute(s -> contexts.create(staff(p), id(root, "root"), n, ifMatch));
    }

    public ApplicationDetail context(AuthAccess.Principal p, String context) {
        return transactions.execute(s -> contexts.get(actor(p), id(context, "context")));
    }

    public ApplicationDetail attach(AuthAccess.Principal p, String context, JsonNode n, String ifMatch) {
        return transactions.execute(s -> contexts.attach(staff(p), id(context, "context"), n, ifMatch));
    }

    public ApplicationDetail addDuty(AuthAccess.Principal p, String context, JsonNode n, String ifMatch) {
        return transactions.execute(s -> contexts.addDuty(staff(p), id(context, "context"), n, ifMatch));
    }

    public ApplicationDetail duty(AuthAccess.Principal p, String duty) {
        return transactions.execute(s -> contexts.duty(actor(p), id(duty, "duty")));
    }

    public EvidenceRequestService.Accepted issue(AuthAccess.Principal p, String context, JsonNode n, String ifMatch) {
        return transactions.execute(s -> requests.create(staff(p), id(context, "context"), n, ifMatch));
    }

    public ApplicationDetail request(AuthAccess.Principal p, String request) {
        return transactions.execute(s -> requests.get(actor(p), id(request, "request")));
    }

    public ApplicationDetail edit(AuthAccess.Principal p, String request, JsonNode n, String ifMatch) {
        return transactions.execute(s -> requests.edit(staff(p), id(request, "request"), n, ifMatch));
    }

    public ApplicationDetail extend(AuthAccess.Principal p, String request, JsonNode n, String ifMatch) {
        return transactions.execute(s -> requests.extend(staff(p), id(request, "request"), n, ifMatch));
    }

    public EvidenceRequestService.Accepted respond(AuthAccess.Principal p, String request, JsonNode n, String ifMatch) {
        return transactions.execute(s -> responses.respond(student(p), id(request, "request"), n, ifMatch));
    }

    public ApplicationDetail check(AuthAccess.Principal p, String item, JsonNode n, String ifMatch) {
        return transactions.execute(s -> verification.check(staff(p), id(item, "item"), n, ifMatch));
    }

    public ApplicationDetail confirm(AuthAccess.Principal p, String item, JsonNode n, String ifMatch) {
        return transactions.execute(s -> verification.confirm(staff(p), id(item, "item"), n, ifMatch));
    }

    public ApplicationDetail note(AuthAccess.Principal p, String duty, JsonNode n, String ifMatch) {
        return transactions.execute(s -> obligations.note(staff(p), id(duty, "duty"), n, ifMatch));
    }

    public ApplicationDetail reuse(AuthAccess.Principal p, String duty, JsonNode n, String ifMatch) {
        return transactions.execute(s -> obligations.reuse(staff(p), id(duty, "duty"), n, ifMatch));
    }

    public Object scan(AuthAccess.Principal p, JsonNode n) {
        return transactions.execute(s -> obligations.scan(staff(p), n));
    }

    public ApplicationDetail close(AuthAccess.Principal p, String id, JsonNode n, String ifMatch, boolean cancel) {
        return transactions.execute(s -> requests.close(staff(p), id(id, "request"), n, ifMatch, cancel));
    }

    public ApplicationDetail existing(AuthAccess.Principal p, String duty, JsonNode n, String ifMatch) {
        return transactions.execute(s -> existingPaper.confirm(staff(p), id(duty, "duty"), n, ifMatch));
    }

    public FoundationAccess.Identity staff(AuthAccess.Principal p) {
        var a = access.management(p);
        return new FoundationAccess.Identity(a.userId(), null, a.principal());
    }

    public FoundationAccess.Identity student(AuthAccess.Principal p) {
        return access.personal(p);
    }

    public FoundationAccess.Identity actor(AuthAccess.Principal p) {
        return access.actor(p);
    }

}
