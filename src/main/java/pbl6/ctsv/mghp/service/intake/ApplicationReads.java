package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeApplicationEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeRelatedPerson;
import pbl6.ctsv.mghp.entity.intake.IntakeSemesterRequest;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplementItem;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.intake.ApplicationWorkflow;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ApplicationReads {

    private final IntakeRepository intakeRepository;

    private final IntakeConfiguration configuration;

    private final ObjectMapper json;

    private final ApplicationWorkflow workflow;

    private final OnlineChecklistRepository checklists;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public ApplicationReads(IntakeRepository intakeRepository, IntakeConfiguration configuration, ObjectMapper json,
            ApplicationWorkflow workflow, OnlineChecklistRepository checklists,
            pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.intakeRepository = intakeRepository;
        this.configuration = configuration;
        this.json = json;
        this.workflow = workflow;
        this.checklists = checklists;
        this.training = training;
    }

    public List<Map<String, Object>> onlineChecklistHistory(long application, Collection<Long> sources) {
        return checklists.history(application, sources);
    }

    public Object form(long student, long roundId) {
        var s = intakeRepository.student(student);
        if (intakeRepository.findDotXetForApplicationForm(roundId).isEmpty())
            throw IntakeProblem.conflict("ROUND_UNAVAILABLE");
        var round = configuration.publicRound(roundId);
        var claims = new LinkedHashMap<String, Object>();
        for (var field : IntakeRules.CLAIMS)
            claims.put(field, wire(s.get(field)));
        var sourceSnapshot = training.capture(student, Long.parseLong(round.get("semesterId").toString()));
        long sourced = IntakeRules.CLAIMS.stream()
            .filter(f -> !Set.of("studentCode", "fullName", "permanentAddress").contains(f) && claims.get(f) != null)
            .count();
        String source = sourced == 0 ? "unavailable"
                : sourced == 9 && sourceSnapshot.program() != null ? "ready" : "partial";
        var policies = IntakeConfiguration.list(round, "policyVersions")
            .stream()
            .map(p -> configuration.publicPolicy(Long.parseLong(p.get("policyVersionId").toString())))
            .toList();
        return map("student",
                map("id", s.get("id"), "studentCode", s.get("studentCode"), "fullName", s.get("fullName")), "round",
                round, "sourceStatus", source, "sourceObservedAt", s.get("observedAt"), "suggestedClaims", claims,
                "studyProcesses", List.of(), "policyVersions", policies, "sourceMode", "sis",
                "trainingSource", sourceSnapshot, "sourceReference", sourceSnapshot.sourceReference());
    }

    public Object list(Identity actor, Long round, String status, int page, int size) {
        return list(actor, round, null, status, page, size);
    }

    public Object list(Identity actor, Long round, Long semester, String status, int page, int size) {
        return list(actor, round, semester, status, page, size, false);
    }

    public Object list(Identity actor, Long round, Long semester, String status, int page, int size, boolean hardCopy) {
        return list(actor, round, semester, status, page, size, hardCopy ? "hard-copy" : null);
    }

    public Object list(Identity actor, Long round, Long semester, String status, int page, int size, String stage) {
        return list(actor, round, semester, status, page, size, stage, null);
    }

    public Object list(Identity actor, Long round, Long semester, String status, int page, int size, String stage,
            String year) {
        var result = workflow.page(actor.studentId(), round, semester, status, page, size, stage, year);
        var items = result.facts().stream().map(facts -> {
            var a = intakeRepository.find(IntakeApplication.class, ((Number) facts.get("id")).longValue());
            var dto = summary(a);
            dto.putAll(workflow.project(facts, actor.studentId() != null));
            if (actor.studentId() == null) {
                var student = intakeRepository.findSinhVienForApplicationList(a.studentId);
                dto.putAll(map("studentId", a.studentId, "studentCode", student.get("studentCode"), "fullName",
                        student.get("fullName")));
                var latest = intakeRepository.versions(a.id).stream().findFirst().orElse(null);
                dto.put("classCode", latest == null ? null : latest.classCode);
                dto.put("policyCode", configuration.policyDisplayCode(a.policyVersionId));
            }
            return dto;
        }).toList();
        return Map.of("items", items, "page", page, "size", size, "totalElements", result.count());
    }

    public IntakeApplication scoped(Identity actor, long id) {
        var root = intakeRepository.root(id);
        if (actor.studentId() != null && !actor.studentId().equals(root.studentId))
            throw IntakeProblem.missing();
        return root;
    }

    public ApplicationDetail detail(IntakeApplication root) {
        return detail(root, false);
    }

    public ApplicationDetail detail(IntakeApplication root, boolean student) {
        var response = applicationSummary(root, student);
        var versions = intakeRepository.versions(root.id).stream().map(v -> {
            var dto = version(v);
            if (v.trainingSourceJson != null) dto.put("trainingSource", training.snapshot(v.trainingSourceJson));
            dto.put("documents", documents(v.id));
            return dto;
        }).toList();
        response.put("submittedVersions", versions);
        response.put("policyCode", configuration.policyDisplayCode(root.policyVersionId));
        var policy = configuration.publicPolicy(root.policyVersionId);
        response.put("policyName", policy.get("name"));
        response.put("documentRequirements",
                IntakeConfiguration.list(policy, "documentGroups")
                    .stream()
                    .flatMap(g -> IntakeConfiguration.list(g, "documents").stream())
                    .map(d -> map("id", d.get("id"), "name", d.get("name")))
                    .toList());
        var round = intakeRepository.findDotXetForApplicationDetail(root.roundId);
        response.putAll(wire(round));
        response.put("supplementRequests",
                intakeRepository.children(IntakeSupplement.class, "applicationId", root.id, "number desc,id desc")
                    .stream()
                    .map(s -> {
                        var answers = intakeRepository.children(IntakeSubmission.class, "supplementId", s.id, "id");
                        return map("id", s.id, "evidenceContextId", s.evidenceContextId, "roundNumber", s.number,
                                "status", s.status, "reason", s.reason, "deadline", s.deadline, "requestedAt",
                                s.requestedAt, "respondedAt", s.respondedAt, "closedAt", s.closedAt, "sourceVersionId",
                                s.baseVersionId, "responseVersionId", answers.isEmpty() ? null : answers.getFirst().id,
                                "general",
                                intakeRepository.children(IntakeSupplementItem.class, "supplementId", s.id, "id")
                                    .stream()
                                    .allMatch(i -> "general".equals(i.type)));
                    })
                    .toList());
        response.put("dispositionHistory", intakeRepository
            .children(IntakeApplicationEvent.class, "applicationId", root.id, "id desc")
            .stream()
            .filter(e -> Set.of("approve_application", "reject_application").contains(e.action == null ? "" : e.action))
            .map(e -> map("id", e.id, "result", e.current, "reason", e.reason, "at", e.createdAt))
            .toList());
        return new ApplicationDetail(response, tag(root, response));
    }

    public Map<String, Object> applicationSummary(IntakeApplication root, boolean student) {
        intakeRepository.flush();
        var response = summary(root);
        response.putAll(workflow.fields(root.id, student));
        return response;
    }

    public List<Map<String, Object>> documents(long versionId) {
        var related = intakeRepository.children(IntakeRelatedPerson.class, "versionId", versionId, "id");
        var indexes = new HashMap<Long, Integer>();
        for (int i = 0; i < related.size(); i++)
            indexes.put(related.get(i).id, i);
        return intakeRepository.children(IntakeDocument.class, "versionId", versionId, "id").stream().map(d -> {
            if (d.personId != null && !indexes.containsKey(d.personId))
                throw new IllegalStateException("Invalid related-person binding");
            return document(d, intakeRepository.fileId(d), indexes.get(d.personId));
        }).toList();
    }

    public Object declaration(IntakeApplication root, long id) {
        var version = intakeRepository.find(IntakeSubmission.class, id);
        if (version == null || !root.id.equals(version.applicationId))
            throw IntakeProblem.missing();
        var result = version(version);
        if (version.trainingSourceJson != null) result.put("trainingSource", training.snapshot(version.trainingSourceJson));
        result.put("claims", claims(version));
        result.put("claimDisplayNames", map("ethnicityId", version.ethnicityName, "classId", version.classCode,
                "cohortId", version.cohortCode, "managementUnitId", version.managementUnitName));
        result.put("statements", statements(version));
        result.put("relatedPeople",
                intakeRepository.children(IntakeRelatedPerson.class, "versionId", id, "id")
                    .stream()
                    .map(IntakeMapping::people)
                    .toList());
        result.put("requestedSemesters",
                intakeRepository.children(IntakeSemesterRequest.class, "versionId", id, "id")
                    .stream()
                    .map(row -> map("semesterId", row.semesterId, "policyVersionId", row.policyVersionId, "requestType",
                            row.requestType, "note", row.note))
                    .toList());
        return result;
    }

    public void match(IntakeApplication root, String supplied) {
        matchTag(detail(root).tag(), supplied);
    }

    public static void matchTag(String expected, String supplied) {
        if (supplied == null)
            throw new IntakeProblem(428, "PRECONDITION_REQUIRED", "If-Match");
        if (!supplied.matches("\"[A-Za-z0-9_-]+\""))
            throw IntakeProblem.invalid("If-Match");
        if (!expected.equals(supplied))
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
    }

    private String tag(IntakeApplication root, Object body) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(("HS03-D|" + root.id + "|application/json|").getBytes(StandardCharsets.UTF_8));
            digest.update(root.fence);
            return "\"" + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(digest.digest(json.writeValueAsBytes(body))) + "\"";
        }
        catch (Exception e) {
            throw new IllegalStateException("Cannot generate application ETag", e);
        }
    }

}
