package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.intake.SubmissionAccepted;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.service.authz.MghpActors;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ApplicationUseCases {

    private final SupplementService supplements;

    private final MghpActors access;

    private final DocumentReviewService reviews;

    private final ApplicationReads reads;

    private final ApplicationService writes;

    private final InboxService inbox;

    private final TransactionTemplate transactions;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public ApplicationUseCases(MghpActors access, ApplicationReads reads, ApplicationService writes, InboxService inbox,
            SupplementService supplements, DocumentReviewService reviews, PlatformTransactionManager manager,
            pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {

        this.access = access;
        this.reads = reads;
        this.writes = writes;
        this.inbox = inbox;
        this.supplements = supplements;
        this.reviews = reviews;
        this.transactions = new TransactionTemplate(manager);
        this.training = training;
    }

    public Object form(AuthAccess.Principal principal, long round) {
        return transactions.execute(s -> {
            training.openRead();
            return reads.form(student(principal, true).studentId(), round);
        });
    }

    public Object list(AuthAccess.Principal principal, Long round, Long semester, String state, int page, int size,
            String stage, String year) {
        if (stage != null && !access.isManagement())
            throw new IntakeProblem(403, "FORBIDDEN", "stage");
        return transactions
            .execute(s -> reads.list(access.actor(principal), round, semester, state, page, size, stage, year));
    }

    public ApplicationDetail detail(AuthAccess.Principal principal, String idHoSo) {
        return transactions.execute(s -> {
            var actor = access.actor(principal);
            return reads.detail(reads.scoped(actor, id(idHoSo, "idHoSo")), actor.studentId() != null);
        });
    }

    public Object declaration(AuthAccess.Principal principal, String idHoSo, String idPhienBan) {
        return transactions.execute(s -> reads.declaration(reads.scoped(access.actor(principal), id(idHoSo, "idHoSo")),
                id(idPhienBan, "idPhienBan")));
    }

    public SubmissionAccepted submit(AuthAccess.Principal principal, Long id, JsonNode body, String ifMatch,
            Instant received) {
        if (id == null) {
            var replay = transactions.execute(s -> writes.acceptedReplay(student(principal, false), body, "initial", null));
            if (replay != null) return accepted(replay);
        }
        var accepted = transactions.execute(s -> {
            if (id == null) training.openRead();
            return writes.submit(student(principal, false), id, body, ifMatch, received);
        });
        return accepted(accepted);
    }

    public ApplicationDetail requestSupplement(AuthAccess.Principal principal, String idHoSo, JsonNode input,
            String ifMatch, Instant received) {
        return transactions
            .execute(s -> supplements.create(specialist(principal), id(idHoSo, "idHoSo"), input, ifMatch, received));
    }

    public ApplicationDetail readSupplement(AuthAccess.Principal principal, String key, boolean context) {
        return transactions.execute(s -> {
            var actor = access.actor(principal);
            long supplementId = id(key, "idYeuCauBoSung");
            return supplements.get(actor, access.isManagement(), supplementId, context);
        });
    }

    public Object extendSupplement(AuthAccess.Principal principal, String idYeuCauBoSung, JsonNode input,
            String ifMatch, Instant received) {
        return transactions.execute(s -> supplements.extend(specialist(principal), id(idYeuCauBoSung, "idYeuCauBoSung"),
                input, ifMatch, received));
    }

    public SubmissionAccepted respondSupplement(AuthAccess.Principal principal, String idYeuCauBoSung, JsonNode input,
            String ifMatch, Instant received) {
        long requestId = id(idYeuCauBoSung, "idYeuCauBoSung");
        var replay = transactions.execute(s -> writes.acceptedReplay(student(principal, false), input,
                "supplement:" + requestId, requestId));
        if (replay != null) return accepted(replay);
        var accepted = transactions.execute(s -> {
            if (input.hasNonNull("sourceReference")) training.openRead();
            return supplements.respond(student(principal, false), id(idYeuCauBoSung, "idYeuCauBoSung"), input, ifMatch, received);
        });
        return accepted(accepted);
    }

    private SubmissionAccepted accepted(ApplicationService.Accepted accepted) {
        return new SubmissionAccepted(accepted.root().id.toString(), accepted.version().id.toString(),
                IntakeMapping.acknowledgement(accepted.root(), accepted.version()), accepted.replay());
    }

    public Object reviewSupplementItem(AuthAccess.Principal principal, String idMuc, JsonNode input, String ifMatch,
            Instant received) {
        return transactions
            .execute(s -> supplements.review(specialist(principal), id(idMuc, "idMuc"), input, ifMatch, received));
    }

    public ApplicationDetail closeSupplement(AuthAccess.Principal principal, String key, String reason, String ifMatch,
            boolean complete, Instant received) {
        return transactions.execute(s -> supplements.close(specialist(principal), id(key, "idYeuCauBoSung"), reason,
                ifMatch, complete, received));
    }

    public Object reviewContext(AuthAccess.Principal principal, String idHoSo) {
        return transactions.execute(s -> {
            specialist(principal);
            return reviews.context(id(idHoSo, "idHoSo"));
        });
    }

    public Object documentCheck(AuthAccess.Principal principal, String key, JsonNode input, String ifMatch,
            boolean hardCopy, Instant received) {
        return transactions.execute(
                s -> reviews.check(specialist(principal), id(key, "idGiayTo"), input, ifMatch, hardCopy, received));
    }

    public Object withdraw(AuthAccess.Principal principal, String idHoSo, String ifMatch, String reason,
            Instant received) {
        return transactions
            .execute(s -> writes.withdraw(student(principal, false), id(idHoSo, "idHoSo"), ifMatch, reason, received));
    }

    public Object conclude(AuthAccess.Principal principal, String idHoSo, String ifMatch, String result, String reason,
            Instant received) {
        return transactions.execute(
                s -> writes.conclude(specialist(principal), id(idHoSo, "idHoSo"), ifMatch, result, reason, received));
    }

    public Object reopen(AuthAccess.Principal principal, String idHoSo) {
        return transactions.execute(s -> {
            reads.scoped(specialist(principal), id(idHoSo, "idHoSo"));
            throw new IntakeProblem(410, "APPLICATION_REOPEN_RETIRED", "request");
        });
    }

    public Object inbox(AuthAccess.Principal principal, String raw, int page, int size) {
        return transactions
            .execute(s -> inbox.list(access.actor(principal).userId(), Boolean.parseBoolean(raw), page, size));
    }

    public Object markRead(AuthAccess.Principal principal, String idThongBao) {
        return transactions.execute(s -> inbox.read(access.actor(principal).userId(), id(idThongBao, "idThongBao")));
    }

    private FoundationAccess.Identity student(AuthAccess.Principal principal, boolean form) {
        FoundationAccess.Identity identity;
        try {
            identity = access.personal(principal);
        }
        catch (FoundationAccess.Failure failure) {
            if (form && failure.status() == 403)
                throw IntakeProblem.conflict("IDENTITY_MAPPING_REQUIRED");
            throw failure;
        }
        if (identity.studentId() == null) {
            if (form)
                throw IntakeProblem.conflict("IDENTITY_MAPPING_REQUIRED");
            throw new IntakeProblem(403, "FORBIDDEN", "request");
        }
        return identity;
    }

    private FoundationAccess.Identity specialist(AuthAccess.Principal principal) {
        return access.management(principal);
    }

}
