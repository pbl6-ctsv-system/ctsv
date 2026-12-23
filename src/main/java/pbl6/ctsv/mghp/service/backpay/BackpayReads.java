package pbl6.ctsv.mghp.service.backpay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.PaidTuitionSource;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.backpay.BackpayConfirmation;
import pbl6.ctsv.mghp.repository.backpay.BackpayRepository;
import pbl6.ctsv.mghp.validator.backpay.BackpayRules;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BackpayReads {

    public final BackpayRepository backpayRepository;

    public final PaidTuitionSource fees;

    public final ObjectMapper json;

    public BackpayReads(BackpayRepository backpayRepository, PaidTuitionSource fees, ObjectMapper json) {
        this.backpayRepository = backpayRepository;
        this.fees = fees;
        this.json = json.copy().findAndRegisterModules();
    }

    public static long number(Object n) {
        return ((Number) n).longValue();
    }

    public static LinkedHashMap<String, Object> values(Object... pairs) {
        var m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2)
            m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }

    public static LocalDate date(Object date) {
        return date instanceof Date d ? d.toLocalDate() : date instanceof LocalDate d ? d : null;
    }

    public String write(Object value) {
        try {
            return json.writeValueAsString(value);
        }
        catch (Exception e) {
            throw new IllegalStateException("Cannot encode backpay snapshot", e);
        }
    }

    public JsonNode tree(String value) {
        try {
            return json.readTree(value);
        }
        catch (Exception e) {
            throw new IllegalStateException("Invalid backpay snapshot", e);
        }
    }

    public String hash(Object value) {
        try {
            return HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(write(value).getBytes(StandardCharsets.UTF_8)));
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public Map<String, Object> source(Map<String, Object> row) {
        var m = new LinkedHashMap<String, Object>();
        row.forEach((k, v) -> m.put(k,
                v instanceof Long ? String.valueOf(v) : v instanceof BigDecimal d ? d.toPlainString() : v));
        return m;
    }

    public record Context(Map<String, Object> body, String tag, String sourceHash, List<PaidTuitionSource.Fact> facts) {
    }

    public Context detail(long roundId, long studentId) {
        var round = backpayRepository.round(roundId);
        var publications = backpayRepository.source(roundId, studentId);
        if (publications.isEmpty())
            throw IntakeProblem.missing();
        var facts = fees.read(List.of(studentId));
        var rates = backpayRepository.rates(List.of(studentId));
        var claims = backpayRepository.claims(List.of(studentId));
        var c = backpayRepository.confirmation(roundId, studentId);
        var terms = terms(round, studentId, facts, rates, claims);
        var selected = c == null ? terms.stream()
            .filter(t -> Boolean.TRUE.equals(t.get("eligible")))
            .map(t -> t.get("semesterId"))
            .toList() : backpayRepository.periods(c.id).stream().map(p -> p.semesterId.toString()).toList();
        var first = publications.getFirst();
        var identity = values("id", Long.toString(studentId), "code", first.get("studentCode"), "name",
                first.get("fullName"), "className", first.get("classCode"));
        var effectiveFacts = facts.stream()
            .filter(f -> f.startsOn() == null || f.startsOn().isBefore(date(round.get("startsOn"))))
            .toList();
        var effectiveRateIds = effectiveFacts.stream()
            .map(PaidTuitionSource.Fact::semesterId)
            .collect(Collectors.toSet());
        String sourceHash = hash(
                Arrays.asList(source(round), publications.stream().map(this::source).toList(), effectiveFacts,
                        rates.stream()
                            .filter(r -> effectiveRateIds.contains(number(r.get("semesterId"))))
                            .map(this::source)
                            .toList()));
        var body = values("round", source(round), "student", identity, "recognizedPolicies",
                publications.stream().map(this::source).toList(), "terms", terms, "selectedSemesterIds", selected,
                "note", c == null ? null : c.note, "confirmation", c == null ? null : confirmation(c), "sourceChanged",
                c != null && !sourceHash.equals(c.sourceHash));
        return new Context(body, "\"" + hash(Arrays.asList(body, claims, sourceHash)) + "\"", sourceHash, facts);
    }

    public List<Map<String, Object>> terms(Map<String, Object> round, long student, List<PaidTuitionSource.Fact> facts,
            List<Map<String, Object>> rates, List<Map<String, Object>> claims) {
        return facts.stream().filter(f -> f.studentId() == student).map(f -> {
            var rate = rates.stream()
                .filter(r -> number(r.get("semesterId")) == f.semesterId() && number(r.get("studentId")) == student)
                .findFirst()
                .map(r -> (BigDecimal) r.get("rate"))
                .orElse(BigDecimal.ZERO);
            var claim = claims.stream()
                .filter(r -> number(r.get("semesterId")) == f.semesterId() && number(r.get("studentId")) == student
                        && number(r.get("roundId")) != number(round.get("id")))
                .findFirst();
            boolean verified = f.present() && "normalized".equals(f.normalizationState())
                    && f.normalizationError() == null && f.sourceHash() != null
                    && f.sourceHash().matches("[0-9a-fA-F]{64}") && "verified".equals(f.milestoneState());
            var reason = BackpayRules.reason(date(round.get("startsOn")), f.startsOn(), f.paid(), rate, verified,
                    claim.isPresent());
            return (Map<String, Object>) values("semesterId", Long.toString(f.semesterId()), "semesterCode",
                    f.semesterCode(), "semesterName", f.semesterName(), "academicYear", f.academicYear(), "startsOn",
                    f.startsOn(), "paidTuition", f.paid() == null ? null : f.paid().toPlainString(), "mghpRate",
                    rate.toPlainString(), "eligible", reason.equals("eligible"), "reason", reason, "tuitionId",
                    Long.toString(f.id()), "sourceHash", f.sourceHash(), "claimedRoundId",
                    claim.map(r -> r.get("roundId").toString()).orElse(null));
        }).toList();
    }

    public Map<String, Object> confirmation(BackpayConfirmation c) {
        var periods = backpayRepository.periods(c.id);
        return values("id", c.id.toString(), "studentId", c.studentId.toString(), "roundId", c.roundId.toString(),
                "revision", c.revision, "note", c.note, "actorId", c.actorId.toString(), "confirmedAt", c.confirmedAt,
                "periods", periods.stream().map(p -> tree(p.dataJson)).toList(), "totalPaidTuition",
                periods.stream().map(p -> p.paid).reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString(),
                "exportState", exportState(c));
    }

    public String exportState(BackpayConfirmation c) {
        boolean any = false;
        for (var e : backpayRepository.allExports(c.roundId)) {
            for (var r : tree(e.dataJson).path("records"))
                if (r.path("studentId").asText().equals(c.studentId.toString())) {
                    any = true;
                    if (r.path("revision").asInt() == c.revision)
                        return "exported";
                }
        }
        return any ? "needs_export" : "not_exported";
    }

    public Map<String, Object> page(List<?> items, int page, int size, long total) {
        return values("items", items, "page", page, "size", size, "totalElements", total, "hasNext",
                (long) page * size + items.size() < total);
    }

}
