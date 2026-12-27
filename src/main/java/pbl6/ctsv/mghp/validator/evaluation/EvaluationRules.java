package pbl6.ctsv.mghp.validator.evaluation;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;

public final class EvaluationRules {

    public static final Set<String> RESULTS = Set.of("dat", "khong_dat", "can_xac_minh");

    public static final Set<String> CRITERIA = Set.of("dat", "khong_dat", "can_xac_minh", "chua_xet", "khong_ap_dung");

    public static final Set<String> EVIDENCE = Set.of("dat", "khong_dat", "can_xac_minh", "khong_ap_dung");

    public record Interval(LocalDate from, LocalDate to) {
    }

    /** Owner26/12: enrollment is assumed for current MGHP assessments, not written back to SIS. */
    public static Interval policyWindow(String code, Map<String, Object> policy, Map<String, Object> term) {
        boolean verified = "da_doi_chieu_nguon".equals(policy.get("ruleVerificationStatus"))
                || "M9".equals(code) && "quy_uoc_do_an".equals(policy.get("ruleVerificationStatus"));
        if (!verified || !"verified".equals(term.get("state"))
                || !(term.get("start") instanceof LocalDate semesterFrom)
                || !(term.get("finish") instanceof LocalDate semesterUntil)
                || semesterFrom.isAfter(semesterUntil) || policy.get("effectiveFrom") == null)
            throw conflict("EVALUATION_NOT_READY");
        LocalDate from = LocalDate.parse(policy.get("effectiveFrom").toString());
        if (semesterFrom.isAfter(from)) from = semesterFrom;
        LocalDate until = semesterUntil;
        if (policy.get("effectiveUntil") != null) {
            LocalDate policyUntil = LocalDate.parse(policy.get("effectiveUntil").toString());
            if (policyUntil.isBefore(until)) until = policyUntil;
        }
        if (from.isAfter(until)) throw conflict("EVALUATION_NOT_READY");
        return new Interval(from, until);
    }

    /**
     * Shared P08/EL time boundary; a new source workflow cannot widen an existing benefit
     * rule.
     */
    public static Interval window(String code, Map<String, Object> policy, Map<String, Object> term,
            Map<String, Object> process) {
        boolean verified = "da_doi_chieu_nguon".equals(policy.get("ruleVerificationStatus"))
                || "M9".equals(code) && "quy_uoc_do_an".equals(policy.get("ruleVerificationStatus"));
        if (!"verified".equals(term.get("state")) || !"verified".equals(process.get("state")) || !verified)
            throw conflict("EVALUATION_NOT_READY");
        LocalDate from = (LocalDate) term.get("start"), to = (LocalDate) term.get("finish");
        if (from == null || to == null || process.get("start") == null || policy.get("effectiveFrom") == null)
            throw conflict("EVALUATION_NOT_READY");
        from = Collections.max(List.of(from, (LocalDate) process.get("start"),
                LocalDate.parse(policy.get("effectiveFrom").toString())));
        if (policy.get("effectiveUntil") != null) {
            var end = LocalDate.parse(policy.get("effectiveUntil").toString());
            if (end.isBefore(to))
                to = end;
        }
        if (process.get("finish") instanceof LocalDate end && end.isBefore(to))
            to = end;
        if (from.isAfter(to))
            throw conflict("EVALUATION_NOT_READY");
        return new Interval(from, to);
    }

    public static Interval window(String code, Map<String, Object> policy, Map<String, Object> term,
            pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot source,
            pbl6.ctsv.mghp.dto.source.TrainingSourceResolution resolution) {
        boolean policyVerified = "da_doi_chieu_nguon".equals(policy.get("ruleVerificationStatus"))
                || "M9".equals(code) && "quy_uoc_do_an".equals(policy.get("ruleVerificationStatus"));
        if (!policyVerified || !"verified".equals(term.get("state")) || policy.get("effectiveFrom") == null)
            throw conflict("EVALUATION_NOT_READY");
        var study = pbl6.ctsv.mghp.validator.source.TrainingFactsValidator.window(source, resolution,
                (LocalDate) term.get("start"), (LocalDate) term.get("finish"));
        LocalDate from = study.from();
        LocalDate policyFrom = LocalDate.parse(policy.get("effectiveFrom").toString());
        if (policyFrom.isAfter(from)) from = policyFrom;
        LocalDate until = study.to();
        if (policy.get("effectiveUntil") != null) {
            LocalDate policyUntil = LocalDate.parse(policy.get("effectiveUntil").toString());
            if (policyUntil.isBefore(until)) until = policyUntil;
        }
        if (from.isAfter(until)) throw conflict("EVALUATION_NOT_READY");
        return new Interval(from, until);
    }

    public static void periods(List<Interval> periods, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to))
            throw conflict("EVALUATION_NOT_READY");
        LocalDate end = null;
        for (var p : periods.stream().sorted(Comparator.comparing(Interval::from)).toList()) {
            if (p.from() == null || p.to() == null || p.from().isAfter(p.to()) || p.from().isBefore(from)
                    || p.to().isAfter(to) || end != null && !p.from().isAfter(end))
                throw conflict("EVALUATION_NOT_READY");
            end = p.to();
        }
    }

    public static boolean criterionReady(String result, String note, boolean required, boolean conditional) {
        if (result == null || "chua_xet".equals(result))
            return !required;
        if ("khong_ap_dung".equals(result) && !conditional)
            return false;
        return "dat".equals(result) || note != null && !note.isBlank();
    }

    public static boolean ageReady(String policy, LocalDate birth, LocalDate reference) {
        return !"M3".equals(policy) || birth != null && reference != null && !birth.isAfter(reference);
    }

}
