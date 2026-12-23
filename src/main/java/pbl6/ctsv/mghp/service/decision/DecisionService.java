package pbl6.ctsv.mghp.service.decision;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.decision.DecisionCandidate;
import pbl6.ctsv.mghp.entity.decision.DecisionGrantedPeriod;
import pbl6.ctsv.mghp.entity.decision.DecisionLine;
import pbl6.ctsv.mghp.entity.decision.DecisionMinutes;
import pbl6.ctsv.mghp.entity.decision.DecisionRoot;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;
import pbl6.ctsv.mghp.validator.decision.DeferredCouncilRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionService {

    public record Result(ApplicationDetail detail, boolean created) {
    }

    public final DecisionRepository decisionRepository;

    public final DecisionReads reads;

    public final DecisionSource source;

    public final IntakeConfiguration config;

    public final IntakeRepository intake;

    public final EvaluationRepository evaluations;

    public final Clock clock;

    public DecisionService(DecisionRepository decisionRepository, DecisionReads reads, DecisionSource source,
            IntakeConfiguration config, IntakeRepository intake, EvaluationRepository evaluations, Clock clock) {
        this.decisionRepository = decisionRepository;
        this.reads = reads;
        this.source = source;
        this.config = config;
        this.intake = intake;
        this.evaluations = evaluations;
        this.clock = clock;
    }

    public OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    public void unit(Long id) {
        if (id != null && !decisionRepository.unitExists(id))
            throw invalid("issuingUnitId");
    }

    public DecisionVersion head(DecisionRoot root) {
        return decisionRepository.versions(root.id).getFirst();
    }

    public void editable(DecisionRoot root, DecisionVersion v) {
        if (!Objects.equals(head(root).id, v.id) || v.lockedAt != null || !"draft".equals(v.status))
            throw IntakeProblem.conflict("IMMUTABLE");
    }

    public void sourceStillValid(DecisionRoot root, DecisionVersion v) {
        var current = source.ready(root.roundId);
        if (!Objects.equals(current.sha(), v.sourceHash) || !Objects.equals(current.closedAt(), v.reviewClosedAt))
            throw IntakeProblem.conflict("DECISION_NOT_READY");
    }

    public DecisionRoot lock(long version) {
        config.lockWrites();
        var v = decisionRepository.find(DecisionVersion.class, version);
        var root = decisionRepository.find(DecisionRoot.class, v.rootId);
        config.lock(root.roundId);
        return decisionRepository.lockRoot(root.id);
    }

    public Result create(FoundationAccess.Identity actor, JsonNode body) {
        shape(body, List.of("roundId", "code", "type", "number", "date", "issuingUnitId"));
        long round = id(body.get("roundId"), "roundId");
        String code = text(body.get("code"), "code", 128, true);
        if (!"initial".equals(text(body.get("type"), "type", 128, true)))
            throw invalid("type");
        String number = text(body.get("number"), "number", 128, false);
        LocalDate date = date(body.get("date"), "date", false);
        Long unit = nullableId(body, "issuingUnitId");
        unit(unit);
        config.lock(round);
        var existing = decisionRepository.byRound(round);
        if (existing != null) {
            var first = decisionRepository.versions(existing.id).getLast();
            if (!code.equals(first.code) || !Objects.equals(number, first.number) || !Objects.equals(date, first.date)
                    || !Objects.equals(unit, first.unitId))
                throw IntakeProblem.conflict("DECISION_ALREADY_EXISTS");
            return new Result(reads.version(head(existing).id), false);
        }
        if (decisionRepository.codeExists(code))
            throw IntakeProblem.conflict("DECISION_CODE_CONFLICT");
        var ready = source.ready(round);
        var root = new DecisionRoot();
        root.roundId = round;
        root.code = code;
        root.type = "initial";
        root.number = number;
        root.date = date;
        root.unitId = unit;
        root.actor = actor.userId();
        root.createdAt = now();
        decisionRepository.save(root);
        var v = new DecisionVersion();
        v.rootId = root.id;
        v.revision = 1;
        v.status = "draft";
        v.stage = "before_meeting";
        v.actor = actor.userId();
        v.createdAt = now();
        v.code = code;
        v.number = number;
        v.date = date;
        v.unitId = unit;
        v.sourceHash = ready.sha();
        v.reviewClosedAt = ready.closedAt();
        // Hash is assigned before the first INSERT: all snapshots are append-only
        // thereafter.
        v.hash = reads.hash(map("header", map("code", code, "number", number, "date", date, "issuingUnitId", unit),
                "source", ready.sha(), "candidates", ready.sources()));
        v.lineCount = (int) ready.winners()
            .stream()
            .map(DecisionService::groupKey)
            .distinct()
            .count();
        decisionRepository.save(v);
        snapshot(v, ready);
        evaluations.audit(actor.userId(), "DECISION_CREATE", "mghp_quyet_dinh", root.id,
                "Tạo toàn bộ danh sách đủ căn cứ");
        decisionRepository.refresh(v);
        return new Result(reads.version(v.id), true);
    }

    public void snapshot(DecisionVersion v, DecisionSource.Ready ready) {
        snapshot(v, ready, Map.of());
    }

    public void snapshot(DecisionVersion v, DecisionSource.Ready ready, Map<Long, String> deferred) {
        var candidateIds = new HashMap<Long, Long>();
        var winners = new HashSet<>(ready.winners().stream().map(DecisionRules.Source::period).toList());
        for (var s : ready.sources()) {
            var c = new DecisionCandidate();
            c.versionId = v.id;
            c.evaluationId = s.evaluation();
            c.processId = s.process();
            c.studentId = s.student();
            c.semesterId = s.semester();
            c.scope = s.scope();
            c.rate = s.rate();
            c.from = s.from();
            c.to = s.to();
            c.periodId = s.period();
            c.selection = winners.contains(s.period()) ? "fully_selected" : "not_selected";
            c.reasonCode = winners.contains(s.period()) ? "HIGHEST_M" : "LOWER_RATE_OR_PRIORITY";
            if (deferred.containsKey(s.evaluation())) {
                c.selection = "deferred";
                c.reasonCode = "COUNCIL_DEFERRED";
                c.reason = deferred.get(s.evaluation());
            }
            decisionRepository.save(c);
            candidateIds.put(s.period(), c.id);
        }
        var groups = new LinkedHashMap<String, List<DecisionRules.Source>>();
        for (var s : ready.winners())
            groups.computeIfAbsent(groupKey(s), x -> new ArrayList<>()).add(s);
        for (var group : groups.values()) {
            var s = group.getFirst();
            var e = intake.find(EligibilityEvaluation.class, s.evaluation());
            var submission = intake.find(IntakeSubmission.class,
                    e.updateSubmissionId == null ? e.submissionId : e.updateSubmissionId);
            var l = new DecisionLine();
            l.versionId = v.id;
            l.studentId = s.student();
            l.processId = s.process();
            l.semesterId = s.semester();
            l.policyVersionId = s.policyVersion();
            l.evaluationId = s.evaluation();
            l.benefitId = e.benefitId;
            l.scope = s.scope();
            l.rate = s.rate();
            l.operation = "apply";
            l.submissionId = submission.id;
            l.candidateId = candidateIds.get(s.period());
            l.studentCode = submission.studentCode;
            l.fullName = submission.fullName;
            l.classCode = submission.classId == null ? null : Objects
                .toString(decisionRepository.findLopSinhHoatForDecisionSnapshot(submission.classId).get("ma"), null);
            l.policyName = Objects.toString(config.policy(s.policyVersion()).get("name"), null);
            l.startSemesterId = s.semester();
            l.endSemesterId = s.semester();
            l.from = group.getFirst().from();
            l.to = group.getLast().to();
            l.timeScope = "verified_periods";
            l.hash = reads.hash(map("student", s.student(), "process", s.process(), "semester", s.semester(), "policy",
                    s.policyVersion(), "evaluation", s.evaluation(), "periods", group, "studentCode", l.studentCode,
                    "fullName", l.fullName, "classCode", l.classCode, "policyName", l.policyName));
            decisionRepository.save(l);
            for (var p : group) {
                var g = new DecisionGrantedPeriod();
                g.lineId = l.id;
                g.candidateId = candidateIds.get(p.period());
                g.from = p.from();
                g.to = p.to();
                g.rate = p.rate();
                decisionRepository.save(g);
            }
        }
    }

    public Result meeting(FoundationAccess.Identity actor, long id, JsonNode body, String tag) {
        var keys = new ArrayList<>(List.of("minutesCode", "reference", "meetingAt", "place", "reason"));
        if (body != null && body.has("metadata"))
            keys.add("metadata");
        if (body != null && body.has("deferredOutcomes"))
            keys.add("deferredOutcomes");
        shape(body, keys);
        String code = text(body.get("minutesCode"), "minutesCode", 128, true),
                ref = text(body.get("reference"), "reference", 512, false),
                place = text(body.get("place"), "place", 512, false),
                reason = text(body.get("reason"), "reason", 4000, true);
        OffsetDateTime at;
        try {
            at = OffsetDateTime.parse(text(body.get("meetingAt"), "meetingAt", 64, true))
                .withOffsetSameInstant(ZoneOffset.UTC);
        }
        catch (DateTimeException e) {
            throw invalid("meetingAt");
        }
        if (at.getYear() < 1 || at.getYear() > 9999 || at.toInstant().isAfter(clock.instant()))
            throw invalid("meetingAt");
        String number = null;
        LocalDate date = null;
        Long unit = null;
        if (body.has("metadata")) {
            var n = shape(body.get("metadata"), List.of("number", "date", "issuingUnitId"));
            number = text(n.get("number"), "number", 128, false);
            date = date(n.get("date"), "date", false);
            unit = nullableId(n, "issuingUnitId");
            unit(unit);
        }
        var root = lock(id);
        var old = decisionRepository.find(DecisionVersion.class, id);
        ApplicationReads.matchTag(reads.version(id).tag(), tag);
        if (!body.has("metadata")) {
            number = old.number;
            date = old.date;
            unit = old.unitId;
        }
        var deferred = new LinkedHashMap<Long, String>();
        for (var candidate : decisionRepository.children(DecisionCandidate.class, "versionId", old.id))
            if ("deferred".equals(candidate.selection))
                deferred.put(candidate.evaluationId, candidate.reason);
        var ready = source.ready(root.roundId);
        if (body.has("deferredOutcomes")) {
            deferred.clear();
            deferred.putAll(DeferredCouncilRules.parse(body.get("deferredOutcomes"), ready.sources()));
        }
        long roundSemester = ((Number) decisionRepository.findDotXetForDecisionMeeting(root.roundId).get("id"))
            .longValue();
        if (ready.sources()
            .stream()
            .anyMatch(row -> deferred.containsKey(row.evaluation()) && row.semester() != roundSemester))
            throw IntakeProblem.conflict("CONTINUATION_SEMESTER_CONFLICT");
        var selected = DeferredCouncilRules.selected(ready.sources(), deferred);
        String commandHash = reads.hash(map("minutesCode", code, "reference", ref, "meetingAt", at, "place", place,
                "reason", reason, "metadata", map("number", number, "date", date, "issuingUnitId", unit),
                "deferredOutcomes", deferred));
        var head = head(root);
        if (Objects.equals(head.previousId, id) && Objects.equals(commandHash, head.meetingHash))
            return new Result(reads.version(head.id), false);
        editable(root, old);
        sourceStillValid(root, old);
        if (Objects.equals(old.meetingHash, commandHash))
            return new Result(reads.version(old.id), false);
        if (decisionRepository.minutesCodeExists(code))
            throw IntakeProblem.conflict("MINUTES_CODE_CONFLICT");
        var v = new DecisionVersion();
        v.rootId = root.id;
        v.revision = old.revision + 1;
        v.status = "draft";
        v.stage = "after_meeting";
        v.previousId = id;
        v.reason = reason;
        v.actor = actor.userId();
        v.createdAt = now();
        v.code = old.code;
        v.number = body.has("metadata") ? number : old.number;
        v.date = body.has("metadata") ? date : old.date;
        v.unitId = body.has("metadata") ? unit : old.unitId;
        v.sourceHash = old.sourceHash;
        v.reviewClosedAt = old.reviewClosedAt;
        v.meetingHash = commandHash;
        v.lineCount = (int) selected.stream()
            .map(DecisionService::groupKey)
            .distinct()
            .count();
        v.hash = reads.hash(map("previousDataset", old.hash, "header",
                map("code", v.code, "number", v.number, "date", v.date, "issuingUnitId", v.unitId), "meeting",
                map("code", code, "reference", ref, "at", at, "place", place), "deferredOutcomes", deferred));
        decisionRepository.save(v);
        cloneChildren(decisionRepository.versions(root.id).getLast(), v, deferred);
        var m = new DecisionMinutes();
        m.roundId = root.roundId;
        m.code = code;
        m.reference = ref;
        m.meetingAt = at;
        m.place = place;
        m.status = "draft";
        m.actor = actor.userId();
        m.createdAt = now();
        m.versionId = v.id;
        m.hash = v.hash;
        decisionRepository.save(m);
        decisionRepository.touch(root);
        evaluations.audit(actor.userId(), "DECISION_MEETING", "mghp_phien_ban_qd", v.id, reason);
        decisionRepository.refresh(v);
        return new Result(reads.version(v.id), true);
    }

    public void cloneChildren(DecisionVersion old, DecisionVersion v, Map<Long, String> deferred) {
        var candidates = new HashMap<Long, Long>();
        for (var c : decisionRepository.children(DecisionCandidate.class, "versionId", old.id)) {
            var n = new DecisionCandidate();
            n.versionId = v.id;
            n.evaluationId = c.evaluationId;
            n.processId = c.processId;
            n.studentId = c.studentId;
            n.semesterId = c.semesterId;
            n.scope = c.scope;
            n.rate = c.rate;
            n.from = c.from;
            n.to = c.to;
            n.selection = c.selection;
            n.reasonCode = c.reasonCode;
            n.reason = c.reason;
            n.periodId = c.periodId;
            if (deferred.containsKey(c.evaluationId)) {
                n.selection = "deferred";
                n.reasonCode = "COUNCIL_DEFERRED";
                n.reason = deferred.get(c.evaluationId);
            }
            decisionRepository.save(n);
            candidates.put(c.id, n.id);
        }
        for (var l : decisionRepository.children(DecisionLine.class, "versionId", old.id)) {
            if (deferred.containsKey(l.evaluationId))
                continue;
            var n = new DecisionLine();
            n.versionId = v.id;
            n.studentId = l.studentId;
            n.processId = l.processId;
            n.semesterId = l.semesterId;
            n.policyVersionId = l.policyVersionId;
            n.benefitId = l.benefitId;
            n.evaluationId = l.evaluationId;
            n.scope = l.scope;
            n.rate = l.rate;
            n.operation = l.operation;
            n.hash = l.hash;
            n.submissionId = l.submissionId;
            n.candidateId = candidates.get(l.candidateId);
            n.studentCode = l.studentCode;
            n.fullName = l.fullName;
            n.classCode = l.classCode;
            n.policyName = l.policyName;
            n.startSemesterId = l.startSemesterId;
            n.endSemesterId = l.endSemesterId;
            n.from = l.from;
            n.to = l.to;
            n.timeScope = l.timeScope;
            decisionRepository.save(n);
            for (var g : decisionRepository.children(DecisionGrantedPeriod.class, "lineId", l.id)) {
                var p = new DecisionGrantedPeriod();
                p.lineId = n.id;
                p.candidateId = candidates.get(g.candidateId);
                p.from = g.from;
                p.to = g.to;
                p.rate = g.rate;
                decisionRepository.save(p);
            }
        }
    }

    private static String groupKey(DecisionRules.Source source) {
        String identity = source.process() == null ? "student:" + source.student() : "process:" + source.process();
        return identity + "|" + source.semester() + "|" + source.scope();
    }

    public ApplicationDetail confirm(FoundationAccess.Identity actor, long id, JsonNode body, String tag) {
        shape(body, List.of("reason"));
        String reason = text(body.get("reason"), "reason", 4000, true);
        var root = lock(id);
        var v = decisionRepository.find(DecisionVersion.class, id);
        ApplicationReads.matchTag(reads.version(id).tag(), tag);
        if (Objects.equals(head(root).id, v.id) && "locked".equals(v.status))
            return reads.version(id);
        editable(root, v);
        if (!"after_meeting".equals(v.stage)
                || decisionRepository.children(DecisionMinutes.class, "versionId", id).size() != 1)
            throw IntakeProblem.conflict("DECISION_NOT_READY");
        sourceStillValid(root, v);
        var at = now();
        decisionRepository.lockVersion(v, actor.userId(), at);
        decisionRepository.councilClosed(root.roundId, actor.userId(), at);
        decisionRepository.touch(root);
        evaluations.audit(actor.userId(), "DECISION_CONFIRM", "mghp_phien_ban_qd", id, reason);
        return reads.version(id);
    }

}
