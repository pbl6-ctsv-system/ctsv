package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.config.SigningOptions;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.signing.SigningSupportCertificateMonitor;
import pbl6.ctsv.mghp.entity.signing.SigningSupportRenewal;
import pbl6.ctsv.mghp.repository.signing.SigningSupportRepository;
import pbl6.ctsv.mghp.validator.signing.SigningCertificateRules;
import pbl6.ctsv.mghp.validator.signing.SigningFailurePolicy;
import pbl6.ctsv.mghp.validator.signing.SigningSupportRules;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaProviderDtos.CertificateRequest;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificates;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningCertificateService {

    public final SigningSupportRepository signingSupportRepository;

    public final SigningSupportAccess access;

    public final SigningOptions options;

    public final SigningProvider ca;

    public final Clock clock;

    public final TransactionTemplate transactions;

    public SigningCertificateService(SigningSupportRepository signingSupportRepository, SigningSupportAccess access,
            SigningOptions options, SigningProvider ca, Clock clock, PlatformTransactionManager manager) {
        this.signingSupportRepository = signingSupportRepository;
        this.access = access;
        this.options = options;
        this.ca = ca;
        this.clock = clock;
        transactions = new TransactionTemplate(manager);
    }

    public SigningSupportCertificateMonitor scoped(long id) {
        var c = signingSupportRepository.lockCertificate(id);
        if (!options.monitoredSigners().containsKey(c.email))
            throw IntakeProblem.missing();
        return c;
    }

    public List<SigningSupportCertificateMonitor> configured() {
        return options.monitoredSigners().keySet().stream().map(signingSupportRepository::ensureCertificate).toList();
    }

    public Map<String, Object> summary(SigningSupportCertificateMonitor c) {
        var observed = SigningCertificateRules.observe(signingSupportRepository.observation(c), clock.instant());
        var selected = observed.selected();
        String state = c.observation == null ? "unknown" : observed.state();
        var renewal = signingSupportRepository.currentRenewal(c.id);
        if (renewal != null && "approved".equals(renewal.state) && selected != null
                && Objects.equals(renewal.previousCertificate, selected.id()))
            state = "not_ready";
        return map("id", c.id, "email", c.email, "usages", options.monitoredSigners().get(c.email), "state", state,
                "certificateId", selected == null ? null : selected.id(), "serial",
                selected == null ? null : selected.serialNumber(), "ownerDisplay",
                selected == null ? null : selected.userDisplay(), "validFrom",
                selected == null || selected.validFrom() == null ? null : selected.validFrom().toString(), "validTo",
                selected == null || selected.validTo() == null ? null : selected.validTo().toString(), "lastCheckedAt",
                c.checkedAt, "lastSuccessfulAt", c.successfulAt, "checkFailed", c.error != null, "errorCode", c.error,
                "renewal", renewalView(renewal));
    }

    public Map<String, Object> renewalView(SigningSupportRenewal renewal) {
        return renewal == null ? null
                : map("operationId", renewal.operation, "providerRequestId", renewal.providerRequest, "status",
                        renewal.state, "reason", renewal.reason, "adminComment", renewal.comment, "requestedAt",
                        renewal.at, "checkedAt", renewal.checkedAt, "errorCode", renewal.error);
    }

    public ApplicationDetail view(SigningSupportCertificateMonitor c) {
        var b = summary(c);
        b.put("history",
                signingSupportRepository.certHistory(c.id)
                    .stream()
                    .map(h -> map("id", h.id, "kind", h.kind, "text", h.text, "reference", h.reference, "actorId",
                            h.actor, "at", h.at))
                    .toList());
        var actions = new ArrayList<>(List.of("check", "add_note", "renew_help"));
        var renewal = signingSupportRepository.currentRenewal(c.id);
        boolean busy = signingSupportRepository.signerBusy(c.email);
        var selected = SigningCertificateRules.observe(signingSupportRepository.observation(c), clock.instant())
            .selected();
        boolean replacing = renewal != null && "approved".equals(renewal.state)
                && (selected == null || Objects.equals(renewal.previousCertificate, selected.id()));
        if ((renewal == null || !Boolean.TRUE.equals(renewal.open)) && !busy && !replacing)
            actions.add("renew");
        if (renewal != null)
            actions.add("check_renewal");
        b.put("allowedActions", actions);
        b.put("signingInProgress", busy);
        return new ApplicationDetail(b, signingSupportRepository.tag(c));
    }

    public Map<String, Object> list(AuthAccess.Principal p, String filter) {
        return transactions.execute(s -> {
            access.require(p);
            if (!Set.of("all", "attention").contains(filter))
                throw IntakeProblem.invalid("filter");
            var items = configured().stream()
                .map(this::summary)
                .filter(c -> "all".equals(filter) || !"valid".equals(c.get("state"))
                        || Boolean.TRUE.equals(c.get("checkFailed")))
                .toList();
            return map("items", items);
        });
    }

    public ApplicationDetail read(AuthAccess.Principal p, long id) {
        return transactions.execute(s -> {
            access.require(p);
            return view(scoped(id));
        });
    }

    public ApplicationDetail check(AuthAccess.Principal p, long id) {
        long actor = transactions.execute(s -> {
            var a = access.require(p);
            scoped(id);
            return a.userId();
        });
        return checkInternal(id, actor);
    }

    public Map<String, Object> checkAll(AuthAccess.Principal p) {
        var a = transactions.execute(s -> {
            var actor = access.require(p);
            return new CheckSet(actor.userId(), configured().stream().map(c -> c.id).toList());
        });
        for (long id : a.ids())
            checkInternal(id, a.actor());
        return transactions.execute(s -> map("items", configured().stream().map(this::summary).toList()));
    }

    public record CheckSet(long actor, List<Long> ids) {
    }

    public void checkSystem() {
        var ids = transactions.execute(s -> configured().stream().map(c -> c.id).toList());
        for (long id : ids)
            checkInternal(id, null);
    }

    public ApplicationDetail checkInternal(long id, Long actor) {
        String email = transactions.execute(s -> scoped(id).email);
        Certificates observed = null;
        CaFailure failure = null;
        try {
            observed = ca.certificates(email);
            if (!email.equals(observed.email()))
                throw new CaFailure("CA_IDENTITY_INVALID");
        }
        catch (CaFailure e) {
            failure = e;
        }
        Certificates result = observed;
        CaFailure error = failure;
        return transactions.execute(s -> {
            var c = scoped(id);
            c.checkedAt = signingSupportRepository.now();
            if (error == null) {
                c.observation = signingSupportRepository.encode(result);
                c.state = SigningCertificateRules.observe(result, clock.instant()).state();
                c.successfulAt = c.checkedAt;
                c.error = null;
                signingSupportRepository.certEvent(c, actor, "check", "Đã đọc chứng thư CA: " + c.state, null,
                        c.observation);
            }
            else {
                var safe = SigningFailurePolicy.classify("certificate", error);
                c.error = safe.code();
                signingSupportRepository.certEvent(c, actor, "check_failed", safe.adminMessage(), null, null);
            }
            signingSupportRepository.touchCertificate(c);
            return view(c);
        });
    }

    public ApplicationDetail note(AuthAccess.Principal p, long id, JsonNode body, String tag) {
        return transactions.execute(s -> {
            var actor = access.require(p);
            SigningSupportRules.body(body, List.of("text"), List.of("reference"));
            String value = text(body.get("text"), "text", 2000, true), reference = body.hasNonNull("reference")
                    ? text(body.get("reference"), "reference", 200, false) : null;
            var c = scoped(id);
            SigningDocuments.tag(tag, signingSupportRepository.tag(c));
            signingSupportRepository.certEvent(c, actor.userId(), "note", value, reference, null);
            signingSupportRepository.touchCertificate(c);
            signingSupportRepository.audit(actor.userId(), "SIGNING_CERTIFICATE_NOTE", "mghp_theo_doi_chung_thu",
                    c.id.toString());
            return view(c);
        });
    }

    public record RenewalResult(ApplicationDetail detail, boolean created) {
    }

    public record Intent(long id, long certificate, String email, long actor, String reason, boolean created) {
    }

    public RenewalResult renew(AuthAccess.Principal p, long id, JsonNode body, String tag) {
        shape(body, List.of("reason"));
        String reason = text(body.get("reason"), "reason", 1000, true);
        var intent = transactions.execute(s -> {
            var actor = access.require(p);
            var c = scoped(id);
            SigningDocuments.tag(tag, signingSupportRepository.tag(c));
            var current = signingSupportRepository.currentRenewal(id);
            if (current != null && Boolean.TRUE.equals(current.open))
                return new Intent(current.id, id, c.email, actor.userId(), reason, false);
            var observed = SigningCertificateRules.observe(signingSupportRepository.observation(c), clock.instant())
                .selected();
            if (current != null && "approved".equals(current.state)
                    && (observed == null || Objects.equals(current.previousCertificate, observed.id())))
                throw IntakeProblem.conflict("CERTIFICATE_REPLACEMENT_PENDING");
            if (signingSupportRepository.signerBusy(c.email))
                throw IntakeProblem.conflict("CERTIFICATE_SIGNING_IN_PROGRESS");
            var renewal = new SigningSupportRenewal();
            renewal.certificate = id;
            renewal.operation = UUID.randomUUID();
            renewal.state = "intent";
            renewal.open = true;
            renewal.reason = reason;
            renewal.actor = actor.userId();
            renewal.at = signingSupportRepository.now();
            var old = SigningCertificateRules.observe(signingSupportRepository.observation(c), clock.instant())
                .selected();
            renewal.previousCertificate = old == null ? null : old.id();
            signingSupportRepository.save(renewal);
            signingSupportRepository.certEvent(c, actor.userId(), "renew_intent", "Admin xác nhận gửi đề nghị gia hạn.",
                    null, null);
            signingSupportRepository.touchCertificate(c);
            signingSupportRepository.audit(actor.userId(), "SIGNING_CERTIFICATE_RENEW", "mghp_theo_doi_chung_thu",
                    c.id.toString());
            return new Intent(renewal.id, id, c.email, actor.userId(), reason, true);
        });
        if (!intent.created())
            return new RenewalResult(read(p, id), false);
        try {
            var pending = ca.certificateRequests(intent.email(), "pending");
            if (pending.size() > 1)
                throw new CaFailure("CA_RENEW_AMBIGUOUS", 0, true);
            if (pending.size() == 1) {
                recordRequest(intent, pending.getFirst());
                return new RenewalResult(read(p, id), false);
            }
            transactions.executeWithoutResult(s -> {
                access.accepted(p);
                var c = scoped(id);
                var current = signingSupportRepository.currentRenewal(id);
                if (current == null || current.id != intent.id() || !"intent".equals(current.state)
                        || signingSupportRepository.signerBusy(c.email))
                    throw IntakeProblem.conflict("CERTIFICATE_SIGNING_IN_PROGRESS");
            });
            var submitted = ca.renewCertificate(intent.email(), intent.reason());
            recordRequest(intent, submitted);
            return new RenewalResult(read(p, id), true);
        }
        catch (CaFailure failure) {
            if ("CA_RENEW_PENDING".equals(failure.code())) {
                var pending = ca.certificateRequests(intent.email(), "pending");
                if (pending.size() == 1) {
                    recordRequest(intent, pending.getFirst());
                    return new RenewalResult(read(p, id), false);
                }
            }
            transactions.executeWithoutResult(s -> {
                var renewal = signingSupportRepository.find(SigningSupportRenewal.class, intent.id());
                renewal.state = failure.uncertain() ? "unknown" : "failed";
                renewal.open = failure.uncertain();
                renewal.error = SigningFailurePolicy.classify("certificate", failure).code();
                renewal.checkedAt = signingSupportRepository.now();
                var c = scoped(id);
                signingSupportRepository.certEvent(c, intent.actor(), "renew_failed",
                        "Chưa hoàn tất gửi đề nghị gia hạn; đối chiếu trạng thái yêu cầu trước khi gửi tiếp.", null,
                        null);
                signingSupportRepository.touchCertificate(c);
            });
            throw new IntakeProblem(failure.httpStatus() == 400 ? 400 : 503, "CA_RENEWAL_REQUIRES_ATTENTION", "reason");
        }
    }

    public void recordRequest(Intent intent, CertificateRequest request) {
        transactions.executeWithoutResult(s -> {
            var c = scoped(intent.certificate());
            var renewal = signingSupportRepository.find(SigningSupportRenewal.class, intent.id());
            renewal.providerRequest = request.id();
            renewal.state = request.status();
            renewal.open = "pending".equals(request.status());
            renewal.comment = request.adminComment();
            renewal.checkedAt = signingSupportRepository.now();
            renewal.error = null;
            signingSupportRepository.certEvent(c, intent.actor(), "renew_status",
                    "CA ghi nhận yêu cầu gia hạn: " + request.status(), request.id().toString(), null);
            signingSupportRepository.touchCertificate(c);
        });
    }

    public ApplicationDetail checkRenewal(AuthAccess.Principal p, long id) {
        var intent = transactions.execute(s -> {
            var actor = access.require(p);
            var c = scoped(id);
            var renewal = signingSupportRepository.currentRenewal(id);
            if (renewal == null)
                throw IntakeProblem.conflict("RENEWAL_NOT_FOUND");
            return new Intent(renewal.id, id, c.email, actor.userId(), renewal.reason, false);
        });
        UUID target = transactions
            .execute(s -> signingSupportRepository.find(SigningSupportRenewal.class, intent.id()).providerRequest);
        var matches = new ArrayList<CertificateRequest>();
        try {
            for (String status : List.of("pending", "approved", "rejected"))
                for (var request : ca.certificateRequests(intent.email(), status))
                    if (Objects.equals(target, request.id()))
                        matches.add(request);
            if (matches.size() == 1) {
                recordRequest(intent, matches.getFirst());
                if ("approved".equals(matches.getFirst().status()))
                    return checkInternal(id, intent.actor());
            }
            else
                transactions.executeWithoutResult(s -> {
                    var c = scoped(id);
                    var renewal = signingSupportRepository.find(SigningSupportRenewal.class, intent.id());
                    if (target == null) {
                        renewal.state = "unknown";
                        renewal.open = true;
                    }
                    renewal.error = "CA_REQUEST_NOT_FOUND";
                    renewal.checkedAt = signingSupportRepository.now();
                    signingSupportRepository.certEvent(c, intent.actor(), "renew_check",
                            "Chưa xác định được kết quả yêu cầu. Admin đối chiếu với CA, không gửi lại mù.", null,
                            null);
                    signingSupportRepository.touchCertificate(c);
                });
        }
        catch (CaFailure error) {
            throw new IntakeProblem(503, "CA_CERTIFICATE_CHECK_UNAVAILABLE", "request");
        }
        return read(p, id);
    }

}
