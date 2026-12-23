package pbl6.ctsv.mghp.service.backpay;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.backpay.BackpayConfirmation;
import pbl6.ctsv.mghp.entity.backpay.BackpayPeriod;
import pbl6.ctsv.mghp.repository.backpay.BackpayRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.validator.backpay.BackpayRules;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.service.backpay.BackpayReads.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BackpayService {

    public final BackpayRepository backpayRepository;

    public final BackpayReads reads;

    public final MghpActors access;

    public final TransactionTemplate transactions;

    public final Clock clock;

    public final AuthAccess auth;

    public BackpayService(BackpayRepository backpayRepository, BackpayReads reads, MghpActors access,
            PlatformTransactionManager manager, Clock clock, AuthAccess auth) {
        this.backpayRepository = backpayRepository;
        this.reads = reads;
        this.access = access;
        this.transactions = new TransactionTemplate(manager);
        this.clock = clock;
        this.auth = auth;
    }

    public <T> T authorized(AuthAccess.Principal principal, Function<FoundationAccess.Identity, T> action) {
        return transactions.execute(s -> action.apply(access.management(principal)));
    }

    public Map<String, Object> rounds(AuthAccess.Principal p, String q, int page, int size) {
        return authorized(p, a -> {
            long total = backpayRepository.countPublishedRounds(q);
            var items = backpayRepository.findPublishedRounds(q, page, size).stream().map(reads::source).toList();
            return reads.page(items, page, size, total);
        });
    }

    public Map<String, Object> suggestions(AuthAccess.Principal p, long roundId, String query, int page, int size) {
        return authorized(p, a -> {
            var round = backpayRepository.round(roundId);
            var candidates = new LinkedHashMap<Long, Map<String, Object>>();
            long scanned = 0, missingTuition = 0;
            // Scan scalar IDs in bounded batches; only the page's student DTOs are
            // materialized.
            for (int offset = 0;; offset += 256) {
                var ids = backpayRepository.sourceIds(roundId, query, offset, 256);
                if (ids.isEmpty())
                    break;
                scanned += ids.size();
                var facts = reads.fees.read(ids);
                var rates = backpayRepository.rates(ids);
                var claims = backpayRepository.claims(ids);
                var confirmed = new HashMap<Long, Map<String, Object>>();
                for (var row : backpayRepository.findStudentConfirmationSummaries(roundId, ids))
                    confirmed.put(number(row.get("studentId")), row);
                for (long id : ids) {
                    if (facts.stream().noneMatch(f -> f.studentId() == id))
                        missingTuition++;
                    var terms = reads.terms(round, id, facts, rates, claims);
                    long count = terms.stream().filter(t -> Boolean.TRUE.equals(t.get("eligible"))).count();
                    if (count > 0 || confirmed.containsKey(id))
                        candidates.put(id,
                                values("candidateCount", count, "sourceWarnings",
                                        terms.stream().filter(t -> "source_unverified".equals(t.get("reason"))).count(),
                                        "confirmation",
                                        confirmed.containsKey(id)
                                                ? values("revision", confirmed.get(id).get("revision"), "periodCount",
                                                        confirmed.get(id).get("periodCount"))
                                                : null));
                }
                if (ids.size() < 256)
                    break;
            }
            List<Map<String, Object>> items = new ArrayList<>();
            if (!candidates.isEmpty()) {
                // Database applies deterministic pagination after eligibility has been
                // established through the public tuition port.
                var ids = backpayRepository.findOPENJSONForBackpaySuggestions(reads.write(candidates.keySet()),
                        (long) page * size, size);
                for (var row : ids) {
                    long id = number(row.get("id"));
                    var policies = backpayRepository.source(roundId, id).stream().map(reads::source).toList();
                    var first = policies.getFirst();
                    var m = values("studentId", Long.toString(id), "studentCode", first.get("studentCode"), "fullName",
                            first.get("fullName"), "classCode", first.get("classCode"), "recognizedPolicies", policies);
                    m.putAll(candidates.get(id));
                    items.add(m);
                }
            }
            var result = reads.page(items, page, size, candidates.size());
            result.put("round", reads.source(round));
            result.put("scannedStudents", scanned);
            result.put("missingTuitionStudents", missingTuition);
            return result;
        });
    }

    public static Object[] concat(long round, List<Long> ids) {
        var args = new ArrayList<Object>();
        args.add(round);
        args.addAll(ids);
        return args.toArray();
    }

    public BackpayReads.Context detail(AuthAccess.Principal p, long round, long student) {
        return authorized(p, a -> reads.detail(round, student));
    }

    public BackpayReads.Context confirm(AuthAccess.Principal p, long round, long student, JsonNode body, String tag) {
        return authorized(p, a -> {
            IntakeRules.shape(body, Set.of("semesterIds", "note"));
            if (!body.get("semesterIds").isArray())
                throw IntakeProblem.invalid("semesterIds");
            var ids = new ArrayList<Long>();
            for (var id : body.get("semesterIds"))
                ids.add(IntakeRules.id(id, "semesterIds"));
            var note = IntakeRules.text(body.get("note"), "note", 2000, false);
            if (note != null)
                note = note.strip();
            backpayRepository.studentLock(student);
            var current = reads.detail(round, student);
            ApplicationReads.matchTag(current.tag(), tag);
            @SuppressWarnings("unchecked")
            var terms = (List<Map<String, Object>>) current.body().get("terms");
            var allowed = new HashSet<Long>();
            for (var term : terms)
                if (Boolean.TRUE.equals(term.get("eligible")))
                    allowed.add(Long.parseLong(term.get("semesterId").toString()));
            for (long id : ids)
                if (terms.stream()
                    .anyMatch(t -> t.get("semesterId").equals(Long.toString(id))
                            && "already_confirmed".equals(t.get("reason"))))
                    throw IntakeProblem.conflict("BACKPAY_PERIOD_ALREADY_CONFIRMED");
            var selected = BackpayRules.selection(ids, allowed);
            String selectionHash = reads.hash(Arrays.asList(selected, note));
            var c = backpayRepository.confirmation(round, student);
            if (c != null && selectionHash.equals(c.selectionHash) && current.sourceHash().equals(c.sourceHash))
                return current;
            var snapshot = values("round", current.body().get("round"), "student", current.body().get("student"),
                    "recognizedPolicies", current.body().get("recognizedPolicies"), "actorName", auth.accountLabel(p));
            var now = clock.instant().atOffset(ZoneOffset.UTC);
            if (c == null) {
                c = new BackpayConfirmation();
                c.roundId = round;
                c.studentId = student;
                c.note = note;
                c.revision = 1;
                c.sourceHash = current.sourceHash();
                c.selectionHash = selectionHash;
                c.sourceJson = reads.write(snapshot);
                c.actorId = a.userId();
                c.confirmedAt = now;
                backpayRepository.save(c);
            }
            else
                backpayRepository.updateConfirmation(c, note, current.sourceHash(), selectionHash,
                        reads.write(snapshot), a.userId(), now);
            var periods = new ArrayList<BackpayPeriod>();
            for (var t : terms)
                if (selected.contains(Long.parseLong(t.get("semesterId").toString()))) {
                    var period = new BackpayPeriod();
                    period.semesterId = Long.parseLong(t.get("semesterId").toString());
                    period.tuitionId = Long.parseLong(t.get("tuitionId").toString());
                    period.paid = new BigDecimal(t.get("paidTuition").toString());
                    period.rate = BigDecimal.ZERO;
                    period.sourceHash = t.get("sourceHash").toString();
                    period.dataJson = reads.write(t);
                    periods.add(period);
                }
            backpayRepository.replacePeriods(c, periods);
            backpayRepository.audit(a.userId(), "MGHP_BACKPAY_CONFIRM", "mghp_truy_linh_xac_nhan", c.id, c.revision,
                    reads.write(
                            values("source", snapshot, "semesterIds", selected.stream().map(Object::toString).toList(),
                                    "note", note, "sourceHash", current.sourceHash())));
            backpayRepository.flush();
            backpayRepository.clear();
            return reads.detail(round, student);
        });
    }

    public Map<String, Object> confirmations(AuthAccess.Principal p, long round, String query, int page, int size) {
        return authorized(p, a -> {
            backpayRepository.existingRound(round);
            long total = backpayRepository.countConfirmations(round, query);
            var rows = backpayRepository.findConfirmationKeys(round, query, page, size);
            var items = rows.stream().map(r -> {
                var c = backpayRepository.findConfirmation(number(r.get("id")));
                var m = reads.confirmation(c);
                m.put("source", reads.tree(c.sourceJson));
                return m;
            }).toList();
            return reads.page(items, page, size, total);
        });
    }

}
