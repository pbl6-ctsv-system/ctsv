package pbl6.ctsv.mghp.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefit;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefitEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.policy.PolicyDisplayCodes;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BenefitService {

    private final EvaluationRepository evaluationRepository;

    private final EvaluationService evaluations;

    private final IntakeRepository intakeRepository;

    private final ApplicationReads reads;

    private final IntakeConfiguration config;

    public BenefitService(EvaluationRepository evaluationRepository, EvaluationService evaluations,
            IntakeRepository intakeRepository, ApplicationReads reads, IntakeConfiguration config) {
        this.evaluationRepository = evaluationRepository;
        this.evaluations = evaluations;
        this.intakeRepository = intakeRepository;

        this.reads = reads;
        this.config = config;
    }

    public ApplicationDetail read(Identity actor, boolean staff, long id) {
        var b = evaluationRepository.benefit(id);
        if (!staff && !Objects.equals(actor.studentId(), b.studentId))
            throw missing();
        return view(b, staff);
    }

    public Object mine(long student, int page, int size) {
        var items = evaluationRepository.ownedBenefits(student, page, size).stream().map(b -> {
            var policy = evaluationRepository.findChinhSachForBenefitMine(b.policyId);
            return map("id", b.id, "code", b.code, "policyCode", policy.get("code"), "policyName", policy.get("name"),
                    "rate", b.rate == null ? null : b.rate.toPlainString(), "recognizedFrom", b.from, "recognizedUntil",
                    b.to, "revokedOn", b.revokedOn, "status", b.status);
        }).toList();
        return map("items", items, "page", page, "size", size, "totalElements",
                evaluationRepository.ownedBenefitCount(student));
    }

    public Object reviewContext(long id) {
        var benefit = evaluationRepository.benefit(id);
        if (benefit.submissionId == null)
            throw conflict("BENEFIT_UPDATE_CONFLICT");
        var source = intakeRepository.find(IntakeSubmission.class, benefit.submissionId);
        if (source == null)
            throw conflict("BENEFIT_UPDATE_CONFLICT");
        var root = intakeRepository.root(source.applicationId);
        var detail = reads.detail(root).body();
        var versions = intakeRepository.versions(root.id);
        var documents = versions.stream().flatMap(v -> reads.documents(v.id).stream().map(d -> {
            var row = new LinkedHashMap<String, Object>(d);
            row.put("submissionId", v.id);
            return row;
        })).toList();
        var assessments = evaluationRepository.findDanhGiaDieuKienForBenefitReviewContext(id)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        return map("application", detail, "documents", documents, "sourceVersionId", source.id, "evaluations",
                assessments, "updateSubmissions",
                versions.stream()
                    .filter(v -> Objects.equals(v.benefitId, id))
                    .map(v -> map("id", v.id, "revision", v.revision, "policyVersionId", v.policyVersionId,
                            "submittedAt", v.submittedAt))
                    .toList());
    }

    private ApplicationDetail view(EligibilityBenefit b, boolean staff) {
        evaluationRepository.flush();
        var events = evaluationRepository.events(b.id);
        var result = map("id", b.id, "code", b.code, "processId", b.processId, "policyId", b.policyId, "scopeCode",
                b.scopeCode, "status", b.status, "nextReviewOn", b.nextReviewOn, "rate",
                b.rate == null ? null : b.rate.toPlainString(), "recognizedFrom", b.from, "recognizedUntil", b.to,
                "revokedOn", b.revokedOn);
        if (b.programId != null) result.putAll(map("studentId", b.studentId, "programId", b.programId));
        result.put("applicationId", b.submissionId == null ? null
                : wire(intakeRepository.find(IntakeSubmission.class, b.submissionId).applicationId));
        result.put("events", events.stream().map(e -> {
            var row = map("id", e.id, "revision", e.revision, "type", e.type, "effectiveOn", e.effectiveOn);
            if (staff) {
                row.put("reason", e.reason);
                row.put("decisionLineId", wire(e.decisionLineId));
            }
            return row;
        }).toList());
        return new ApplicationDetail(result, staff ? evaluations.tag("benefit:" + b.id, b.fence, result) : null);
    }

    public Object review(long semester, String policyCode, int page, int size) {
        if (!PolicyDisplayCodes.valid(policyCode))
            throw invalid("policyCode");
        var term = evaluationRepository.findHocKyForBenefitReview(semester);
        var all = evaluationRepository.findPolicyContentRevisionForBenefitReview();
        var result = new ArrayList<Map<String, Object>>();
        for (var row : all) {
            String code = (String) row.get("policyCode");
            if (code == null)
                code = "UNMAPPED";
            String ruleCode = Objects.toString(row.get("ruleCode"), "UNMAPPED");
            if (policyCode != null && !policyCode.equals(code))
                continue;
            LocalDate start = (LocalDate) term.get("start"), end = (LocalDate) term.get("finish");
            // A published grant's interval belongs to that term, not the lifetime of its
            // review root.
            // Keeping a root visible never extends its entitlement; a new confirmed
            // source is still required.
            if (start != null && (!Boolean.TRUE.equals(row.get("publishedSource"))
                    && row.get("finish") instanceof LocalDate finish && finish.isBefore(start)
                    || row.get("revoked") instanceof LocalDate revoked && revoked.isBefore(start)))
                continue;
            if (end != null && row.get("start") instanceof LocalDate begin && begin.isAfter(end))
                continue;
            boolean incomplete = !"verified".equals(term.get("state")) || start == null || end == null
                    || !"verified".equals(row.get("cycle")) || row.get("nextReviewOn") == null
                    || row.get("mode") == null
                    || ("M8".equals(ruleCode) || "theo_don_vi_cong_tac".equals(row.get("mode")))
                            && (row.get("unitGroup") == null || "unverified".equals(row.get("unitGroup")));
            boolean activeUpdate = !evaluationRepository.findYeuCauBoSungForBenefitReview(row.get("id")).isEmpty();
            boolean updated = !evaluationRepository.findPhienBanHoSoForBenefitReview(row.get("id"), semester).isEmpty();
            var definitiveRows = evaluationRepository.findDanhGiaDieuKienForBenefitReview(row.get("id"), semester);
            var observations = evaluationRepository.findBienDongQuyenHuongForBenefitReview(row.get("id"));
            var latestObservation = observations.getFirst().get("observedAt");
            boolean changed = row.get("reason") instanceof String reason && !reason.isBlank()
                    && (definitiveRows.isEmpty() || latestObservation instanceof OffsetDateTime observed
                            && definitiveRows.getFirst().get("assessedAt") instanceof OffsetDateTime assessed
                            && observed.isAfter(assessed));
            boolean uncertain = !evaluationRepository.findDanhGiaDieuKienForBenefitReview2(row.get("id"), semester)
                .isEmpty();
            boolean due = incomplete || activeUpdate || changed || uncertain || Set.of("M4", "M9").contains(ruleCode)
                    || "moi_hoc_ky".equals(row.get("mode")) && !updated
                    || end != null && row.get("nextReviewOn") instanceof LocalDate date && !date.isAfter(end);
            boolean definitive = !definitiveRows.isEmpty();
            if (!due || definitive && !incomplete && !activeUpdate && !changed)
                continue;
            var item = new LinkedHashMap<String, Object>();
            for (String key : List.of("id", "code", "processId", "policyId", "nextReviewOn", "status", "studentId",
                    "studentCode", "fullName"))
                item.put(key, wire(row.get(key)));
            item.put("reviewReason", incomplete ? "Cần xác minh mốc kỳ, chu kỳ hoặc ngày rà soát."
                    : changed ? row.get("reason") : "Cần rà soát điều kiện và minh chứng cho học kỳ.");
            result.add(item);
        }
        long skip = (long) page * size;
        return map("items", result.stream().skip(skip).limit(size).toList(), "page", page, "size", size,
                "totalElements", result.size(), "policyCodes",
                all.stream().map(v -> Objects.toString(v.get("policyCode"), "UNMAPPED")).distinct().sorted().toList());
    }

    public ApplicationDetail observe(Identity actor, long id, JsonNode body, String tag) {
        config.lockWrites();
        shape(body, List.of("nextReviewOn", "reviewReason", "cycleVerificationStatus", "updateMode",
                "employmentUnitGroup"));
        var b = evaluationRepository.benefit(id);
        ApplicationReads.matchTag(view(b, true).tag(), tag);
        String status = EvaluationService.choice(body, "cycleVerificationStatus", Set.of("unverified", "verified"));
        String mode = text(body.get("updateMode"), "updateMode", 128, false),
                group = text(body.get("employmentUnitGroup"), "employmentUnitGroup", 128, false);
        String reason = text(body.get("reviewReason"), "reviewReason", 4000, true);
        if (mode != null
                && !Set.of("mot_lan_cap_nhat_khi_thay_doi", "moi_hoc_ky", "theo_don_vi_cong_tac").contains(mode))
            throw invalid("updateMode");
        if (group != null && !Set.of("dut", "udn_member", "other_verified", "unverified").contains(group))
            throw invalid("employmentUnitGroup");
        var policy = (String) evaluationRepository.findChinhSachForBenefitObserve(b.policyId).get("ma");
        if ("verified".equals(status) && (mode == null || ("theo_don_vi_cong_tac".equals(mode) || "M8".equals(policy))
                && (group == null || "unverified".equals(group))))
            throw invalid("cycleVerificationStatus");
        b.nextReviewOn = date(body.get("nextReviewOn"), "nextReviewOn", false);
        b.reviewReason = reason;
        b.cycleStatus = status;
        b.updateMode = mode;
        b.employmentUnitGroup = group;
        b.updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
        var former = evaluationRepository.events(id);
        var event = new EligibilityBenefitEvent();
        event.benefitId = b.id;
        event.type = "review_observation";
        event.reason = reason;
        event.actor = actor.userId();
        event.at = b.updatedAt;
        event.revision = former.isEmpty() ? 1 : Math.addExact(former.getFirst().revision, 1);
        event.previousId = former.isEmpty() ? null : former.getFirst().id;
        event.nextReviewOn = b.nextReviewOn;
        event.updateMode = mode;
        evaluationRepository.save(event);
        evaluationRepository.audit(actor.userId(), "observe_benefit", "benefit", id, reason);
        evaluationRepository.refresh(b);
        return view(b, true);
    }

    public ApplicationDetail requestUpdate(Identity actor, long id, JsonNode input, String tag) {
        config.lockWrites();
        evaluationRepository.benefit(id);
        throw new IntakeProblem(410, "EVIDENCE_UPDATE_WORKFLOW_MOVED", "request");
    }

}
