package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeApplicationEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeComparison;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeEvidenceLink;
import pbl6.ctsv.mghp.entity.intake.IntakeRelatedPerson;
import pbl6.ctsv.mghp.entity.intake.IntakeSemesterRequest;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplementItem;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.intake.ApplicationDispositionRules;
import pbl6.ctsv.mghp.validator.intake.SupplementRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service("mghpApplicationService")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ApplicationService {

    public record Accepted(IntakeApplication root, IntakeSubmission version, boolean replay) {
    }

    public static final List<String> FIELDS = List.of("operationId", "roundId", "sourceReference", "policyVersionId",
            "claims", "requestedSemesterIds", "statements", "relatedPeople", "documents");

    public static final List<String> LEGACY_FIELDS = List.of("operationId", "roundId", "studyProcessId", "policyVersionId",
            "claims", "requestedSemesterIds", "statements", "relatedPeople", "documents");

    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    private final IntakeRepository intakeRepository;

    private final ApplicationReads reads;

    private final IntakeConfiguration configuration;

    private final ObjectMapper json;

    private final Clock clock;

    private final InboxService inbox;

    private final OnlineChecklistRepository checklists;

    public ApplicationService(IntakeRepository intakeRepository, ApplicationReads reads,
            IntakeConfiguration configuration, ObjectMapper json, Clock clock, InboxService inbox,
            OnlineChecklistRepository checklists, pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.intakeRepository = intakeRepository;
        this.reads = reads;
        this.configuration = configuration;
        this.json = json;
        this.clock = clock;
        this.inbox = inbox;
        this.checklists = checklists;
        this.training = training;
    }

    public Instant received() {
        return clock.instant();
    }

    /** Read-only fast path: a committed receipt is independent of today's SIS availability. */
    public Accepted acceptedReplay(Identity actor, JsonNode body, String kind, Long supplementId) {
        var previous = intakeRepository.replay(operation(body.get("operationId")));
        if (previous == null) return null;
        var root = reads.scoped(actor, previous.applicationId);
        boolean sameTarget = supplementId == null ? "initial".equals(previous.type)
                : Objects.equals(previous.supplementId, supplementId);
        if (!sameTarget || !hash(kind, body).equals(previous.hash))
            throw IntakeProblem.conflict("SUBMISSION_KEY_CONFLICT");
        return new Accepted(root, previous, true);
    }

    public Accepted submit(Identity actor, Long target, JsonNode body, String tag, Instant received) {
        if (target != null) {
            reads.scoped(actor, target);
            throw new IntakeProblem(410, "APPLICATION_REOPEN_RETIRED", "request");
        }
        configuration.lockWrites();
        shape(body, FIELDS);
        long round = id(body.get("roundId"), "roundId");
        long policyVersion = id(body.get("policyVersionId"), "policyVersionId");
        UUID operation = operation(body.get("operationId"));
        String hash = hash("initial", body);
        long student = actor.studentId();
        intakeRepository.lockOperation(operation);
        var previous = intakeRepository.replay(operation);
        if (previous != null) {
            var root = reads.scoped(actor, previous.applicationId);
            boolean sameTarget = "initial".equals(previous.type);
            if (!sameTarget || !hash.equals(previous.hash))
                throw IntakeProblem.conflict("SUBMISSION_KEY_CONFLICT");
            return new Accepted(root, previous, true);
        }
        configuration.lock(round);
        configuration.requireIntakeOpen(round);
        var currentRound = availableRound(round);
        if (!configuration.receives(currentRound, received))
            throw IntakeProblem.conflict("SUBMISSION_NOT_ALLOWED");
        if (IntakeConfiguration.list(currentRound, "policyVersions")
            .stream()
            .noneMatch(p -> Long.toString(policyVersion).equals(p.get("policyVersionId")))) {
            throw IntakeProblem.conflict("SUBMISSION_NOT_ALLOWED");
        }
        var policy = configuration.policy(policyVersion);
        long policyId = Long.parseLong(policy.get("policyId").toString());
        var root = intakeRepository.applicationForStudent(round, student, policyId);
        if (root != null)
            throw IntakeProblem.conflict("APPLICATION_EXISTS");
        return persistSubmission(actor, root, round, null, policyVersion, body, operation, hash, received, null);
    }

    public Accepted persistSubmission(Identity actor, IntakeApplication root, long round, Long process,
            long policyVersion, JsonNode body, UUID operation, String hash, Instant received,
            IntakeSupplement supplement) {
        var policy = configuration.policy(policyVersion);
        long policyId = Long.parseLong(policy.get("policyId").toString());
        long student = actor.studentId();
        boolean initial = root == null;
        var v = new IntakeSubmission();
        pbl6.ctsv.mghp.dto.source.TrainingSourceSnapshot trainingSnapshot = null;
        if (initial || "sis".equals(root.sourceMode) || body.has("sourceReference")) {
            if (!body.hasNonNull("sourceReference")) throw invalid("sourceReference");
            long semesterId = Long.parseLong(configuration.publicRound(round).get("semesterId").toString());
            trainingSnapshot = training.capture(student, semesterId);
            training.requireReference(trainingSnapshot, body.get("sourceReference"));
            long programId = Long.parseLong(trainingSnapshot.program().id());
            training.requireProgram(student, programId);
            if (root != null) {
                Long originalProgram = training.program(root.programId, root.processId);
                if (originalProgram == null || originalProgram.longValue() != programId)
                    throw IntakeProblem.conflict("APPLICATION_IDENTITY_CONFLICT");
            }
            v.trainingSourceJson = training.encode(trainingSnapshot);
        }
        claims(v, body.get("claims"));
        statements(v, body.get("statements"));
        if (!Boolean.TRUE.equals(v.declarationConfirmed))
            throw invalid("declarationConfirmed");
        if (Boolean.TRUE.equals(policy.get("firstDegreeRequired")) && v.firstDegree == null)
            throw invalid("firstDegree");
        var source = intakeRepository.student(student);
        if (!v.studentCode.equals(source.get("studentCode")))
            throw new IntakeProblem(400, "STUDENT_IDENTITY_MISMATCH", "studentCode");
        var names = intakeRepository.findDanTocForApplicationPersistSubmission(v.ethnicityId, v.classId, v.cohortId,
                v.managementUnitId);
        if (names.isEmpty())
            throw invalid("claims");
        var name = names.getFirst();
        v.ethnicityName = (String) name.get("ethnicity");
        v.classCode = (String) name.get("classCode");
        v.cohortCode = (String) name.get("cohortCode");
        v.managementUnitName = (String) name.get("unit");
        var people = array(body.get("relatedPeople"), "relatedPeople", false).stream().map(n -> {
            var row = new IntakeRelatedPerson();
            people(row, n);
            if (row.statusFrom != null && row.statusUntil != null && row.statusUntil.isBefore(row.statusFrom))
                throw invalid("statusUntil");
            if (row.ethnicityId != null
                    && intakeRepository.findDanTocForApplicationPersistSubmission2(row.ethnicityId).isEmpty())
                throw invalid("ethnicityId");
            if (row.workplaceUnitId != null
                    && intakeRepository.findDonViForApplicationPersistSubmission(row.workplaceUnitId).isEmpty())
                throw invalid("workplaceUnitId");
            return row;
        }).toList();
        var semesters = new LinkedHashSet<Long>();
        for (var n : array(body.get("requestedSemesterIds"), "requestedSemesterIds", true)) {
            long semester = id(n, "requestedSemesterIds");
            if (!semesters.add(semester)
                    || intakeRepository.findHocKyForApplicationPersistSubmission(semester).isEmpty())
                throw invalid("requestedSemesterIds");
        }
        var docs = parseDocuments(body.get("documents"), policy, people, configuration.policyCode(policyVersion));
        var now = received.atOffset(ZoneOffset.UTC);
        if (root == null) {
            root = new IntakeApplication();
            root.code = "MGHP-" + UUID.randomUUID();
            root.studentId = student;
            root.roundId = round;
            root.processId = process;
            root.programId = Long.parseLong(trainingSnapshot.program().id());
            root.sourceMode = "sis";
            root.policyId = policyId;
            root.policyVersionId = policyVersion;
            root.status = "submitted";
            root.source = "portal";
            root.submittedAt = now;
            root.createdAt = now;
            root.updatedAt = now;
            root.createdBy = actor.userId();
            intakeRepository.save(root);
        }
        v.applicationId = root.id;
        v.operationId = operation;
        v.hash = hash;
        v.actorId = actor.userId();
        v.type = initial ? "initial" : "resubmission";
        if (supplement != null) {
            v.type = "initial_supplement".equals(supplement.updateType) ? "supplement" : supplement.updateType;
            v.supplementId = supplement.id;
            v.benefitId = supplement.benefitId;
        }
        v.revision = initial ? 1 : intakeRepository.versions(root.id).stream().findFirst().orElseThrow().revision + 1;
        v.submittedAt = now;
        v.createdAt = now;
        v.roundId = round;
        v.policyVersionId = policyVersion;
        v.sourceAt = (OffsetDateTime) source.get("observedAt");
        var comparison = compare(v, source);
        intakeRepository.save(v);
        for (var person : people) {
            person.versionId = v.id;
            intakeRepository.save(person);
        }
        var files = new HashMap<Long, String>();
        for (long file : docs.stream().map(Attached::fileId).distinct().sorted().toList()) {
            files.put(file, intakeRepository.fileHash(actor.userId(), file, root));
        }
        for (var entry : docs) {
            IntakeDocument document = entry.document();
            document.versionId = v.id;
            document.actorId = actor.userId();
            document.submittedAt = now;
            document.createdAt = now;
            document.hash = files.get(entry.fileId());
            document.personId = entry.personIndex() == null ? null : people.get(entry.personIndex()).id;
            intakeRepository.save(document);
            var link = new IntakeEvidenceLink();
            link.documentId = document.id;
            link.fileId = entry.fileId();
            intakeRepository.save(link);
        }
        for (long semester : semesters) {
            var row = new IntakeSemesterRequest();
            row.versionId = v.id;
            row.semesterId = semester;
            row.policyVersionId = policyVersion;
            intakeRepository.save(row);
        }
        for (var row : comparison) {
            row.versionId = v.id;
            intakeRepository.save(row);
        }
        if (supplement == null) {
            if (!initial)
                intakeRepository.change(root, "submitted", now, null);
            event(root, v, actor.userId(), v.type, initial ? null : "reopened", "submitted", null, now, null);
            inbox.publish(root, actor.userId(), actor.userId(), "Đã tiếp nhận hồ sơ", now);
        }
        intakeRepository.flush();
        return new Accepted(root, v, false);
    }

    public Object withdraw(Identity actor, long id, String tag, String reason, Instant received) {
        configuration.lockWrites();
        var root = reads.scoped(actor, id);
        configuration.requireIntakeOpen(root.roundId);
        ApplicationReads.matchTag(reads.detail(root, true).tag(), tag);
        var now = received.atOffset(ZoneOffset.UTC);
        String prior = root.status;
        if ("withdrawn".equals(prior))
            return reads.applicationSummary(root, true);
        String rejection = "APPLICATION_NOT_WITHDRAWABLE";
        if (intakeRepository.confirmed(root))
            throw IntakeProblem.conflict(rejection);
        String next = "withdrawn";
        if (prior == null
                || !Set.of("submitted", "processing", "supplementing", "supplement_responded").contains(prior))
            throw IntakeProblem.conflict(rejection);
        for (var supplement : intakeRepository.children(IntakeSupplement.class, "applicationId", root.id, "id")) {
            if (supplement.status != null && Set.of("completed", "cancelled").contains(supplement.status))
                continue;
            supplement.status = "cancelled";
            supplement.closedAt = now;
            event(root, null, actor.userId(), "cancel_supplement", prior, next, reason, now, supplement.id);
        }
        intakeRepository.change(root, next, now, reason);
        event(root, null, actor.userId(), "withdraw", prior, next, reason, now, null);
        var recipient = (Long) intakeRepository.findSinhVienForApplicationWithdraw(root.studentId).get("nguoi_dung_id");
        if (recipient != null)
            inbox.publish(root, actor.userId(), recipient, "Hồ sơ đã được rút", now);
        return reads.applicationSummary(root, actor.studentId() != null);
    }

    public Object conclude(Identity actor, long id, String tag, String result, String reason, Instant received) {
        configuration.lockWrites();
        long round = (Long) intakeRepository.findHoSoForApplicationConclude(id).get("dot_xet_id");
        configuration.lock(round);
        var root = intakeRepository.root(id);
        configuration.requireIntakeOpen(round);
        reads.match(root, tag);
        if (result.equals(root.status))
            return reads.applicationSummary(root, false);
        if (!ApplicationDispositionRules.accepts(root.status) || intakeRepository.confirmed(root))
            throw IntakeProblem.conflict("APPLICATION_NOT_REVIEWABLE");
        var pending = intakeRepository.children(IntakeSupplement.class, "applicationId", id, "id")
            .stream()
            .filter(s -> s.status == null || SupplementRules.ACTIVE.contains(s.status))
            .toList();
        var now = received.atOffset(ZoneOffset.UTC);
        if ("approved".equals(result)) {
            var versions = intakeRepository.versions(id);
            if (versions.isEmpty())
                throw IntakeProblem.conflict("APPLICATION_NOT_REVIEWABLE");
            var documents = intakeRepository.children(IntakeDocument.class, "versionId", versions.getFirst().id, "id");
            if (documents.isEmpty())
                throw IntakeProblem.conflict("APPLICATION_REVIEW_INCOMPLETE");
            for (var document : documents) {
                var checks = new LinkedHashMap<String, String>();
                for (var check : intakeRepository.children(IntakeDocumentCheck.class, "documentId", document.id,
                        "id desc"))
                    if (check.kind != null && check.result != null)
                        checks.putIfAbsent(check.kind, check.result);
                if (!ApplicationDispositionRules.pdfReady(checks))
                    throw IntakeProblem.conflict("APPLICATION_REVIEW_INCOMPLETE");
            }
            for (var s : pending)
                if (!"responded".equals(s.status)
                        || intakeRepository.children(IntakeSupplementItem.class, "supplementId", s.id, "id")
                            .stream()
                            .anyMatch(i -> !"general".equals(i.type)))
                    throw IntakeProblem.conflict("APPLICATION_REVIEW_INCOMPLETE");
            checklists.approve(root, versions.getFirst(), actor.userId(), now);
        }
        for (var supplement : pending) {
            String prior = supplement.status;
            if ("approved".equals(result))
                for (var item : intakeRepository.children(IntakeSupplementItem.class, "supplementId", supplement.id,
                        "id")) {
                    item.result = "satisfied";
                    item.reviewerId = actor.userId();
                    item.reviewedAt = now;
                }
            intakeRepository.changeSupplement(supplement, "approved".equals(result) ? "completed" : "cancelled",
                    supplement.deadline, supplement.respondedAt, now);
            event(root, null, actor.userId(), "approved".equals(result) ? "complete_supplement" : "cancel_supplement",
                    prior, supplement.status, reason, now, supplement.id);
        }
        String previous = root.status;
        intakeRepository.change(root, result, now, null);
        event(root, null, actor.userId(), "approved".equals(result) ? "approve_application" : "reject_application",
                previous, result, reason, now, null);
        var recipient = (Long) intakeRepository.findSinhVienForApplicationConclude(root.studentId).get("nguoi_dung_id");
        if (recipient != null)
            inbox.publish(root, actor.userId(), recipient,
                    "approved".equals(result) ? "Hồ sơ đã được đồng ý" : "Hồ sơ bị từ chối", now);
        return reads.applicationSummary(root, false);
    }

    private Map<String, Object> availableRound(long id) {
        return availableRound(id, "SUBMISSION_NOT_ALLOWED");
    }

    private Map<String, Object> availableRound(long id, String code) {
        if (intakeRepository.findDotXetForApplicationAvailableRound(id).isEmpty())
            throw IntakeProblem.conflict(code);
        return configuration.publicRound(id);
    }

    private record Attached(IntakeDocument document, long fileId, Integer personIndex) {
    }

    private List<Attached> parseDocuments(JsonNode nodes, Map<String, Object> policy, List<IntakeRelatedPerson> people,
            String policyCode) {
        var groups = IntakeConfiguration.list(policy, "documentGroups");
        var requirements = new HashMap<Long, Map<String, Object>>();
        for (var group : groups)
            for (var item : IntakeConfiguration.list(group, "documents"))
                requirements.put(Long.parseLong(item.get("id").toString()), item);
        var seen = new HashSet<Long>();
        var residenceSubjects = new HashSet<String>();
        List<Attached> result = new ArrayList<>();
        for (var n : array(nodes, "documents", true)) {
            shape(n, DOCUMENT);
            var doc = new IntakeDocument();
            doc.requirementId = id(n.get("requirementId"), "requirementId");
            var requirement = requirements.get(doc.requirementId);
            if (requirement == null || !seen.add(doc.requirementId))
                throw invalid("requirementId");
            doc.code = (String) requirement.get("code");
            doc.documentNumber = text(n.get("documentNumber"), "documentNumber", 128, false);
            doc.issuer = text(n.get("issuer"), "issuer", 512, false);
            doc.issuedOn = date(n.get("issuedOn"), "issuedOn", false);
            doc.expiresOn = date(n.get("expiresOn"), "expiresOn", false);
            if (doc.issuedOn != null && doc.expiresOn != null && doc.expiresOn.isBefore(doc.issuedOn))
                throw invalid("expiresOn");
            var index = n.get("relatedPersonIndex");
            Integer person = null;
            if (!index.isNull()) {
                if (!index.isIntegralNumber() || !index.canConvertToInt() || index.intValue() < 0
                        || index.intValue() >= people.size())
                    throw invalid("relatedPersonIndex");
                person = index.intValue();
            }
            String subject = (String) requirement.get("evidenceSubject");
            if ("sinh_vien".equals(subject) && person != null)
                throw invalid("relatedPersonIndex");
            if ("cha_hoac_me".equals(subject) && (person == null || !isParent(people.get(person).relation)))
                throw invalid("relatedPersonIndex");
            if ("xac_nhan_cu_tru".equals(requirement.get("type")) && subject != null)
                residenceSubjects.add(subject);
            result.add(new Attached(doc, id(n.get("fileId"), "fileId"), person));
        }
        for (var group : groups) {
            long covered = IntakeConfiguration.list(group, "documents")
                .stream()
                .filter(d -> seen.contains(Long.parseLong(d.get("id").toString())))
                .count();
            if (!(group.get("minimumRequired") instanceof Number min) || covered < min.intValue())
                throw invalid("documents");
        }
        if ("M6".equals(policyCode) && !residenceSubjects.containsAll(Set.of("sinh_vien", "cha_hoac_me")))
            throw invalid("documents");
        return result;
    }

    private static boolean isParent(String relation) {
        if (relation == null)
            return false;
        return Set.of("cha", "me", "mẹ", "bố", "bo", "ba", "father", "mother")
            .contains(relation.strip().toLowerCase(Locale.ROOT));
    }

    private List<IntakeComparison> compare(IntakeSubmission v, Map<String, Object> source) {
        var claims = claims(v);
        List<IntakeComparison> rows = new ArrayList<>();
        boolean differs = false, missing = false;
        for (String field : CLAIMS) {
            var row = new IntakeComparison();
            row.field = field;
            row.claimed = Objects.toString(claims.get(field), null);
            row.source = Objects.toString(wire(source.get(field)), null);
            boolean same = Objects.equals(row.claimed, row.source);
            if ("fullName".equals(field) && row.source != null)
                same = normalizedName(row.claimed).equals(normalizedName(row.source));
            row.result = row.source == null ? "khong_co_nguon" : same ? "trung_khop" : "khac_biet";
            row.observedAt = v.sourceAt;
            differs |= "khac_biet".equals(row.result);
            missing |= "khong_co_nguon".equals(row.result);
            rows.add(row);
        }
        v.comparisonStatus = differs ? "khac_biet" : missing ? "khong_co_nguon" : "trung_khop";
        return rows;
    }

    private static String normalizedName(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
            .strip()
            .replaceAll("(?U)\\s+", " ")
            .toLowerCase(Locale.ROOT);
    }

    private void event(IntakeApplication root, IntakeSubmission v, long user, String action, String prior, String next,
            String reason, OffsetDateTime now, Long supplement) {
        var row = new IntakeApplicationEvent();
        row.applicationId = root.id;
        row.versionId = v == null ? null : v.id;
        row.actorId = user;
        row.actorType = "user";
        row.action = action;
        row.previous = prior;
        row.current = next;
        row.reason = reason;
        row.createdAt = now;
        row.requestId = v == null ? UUID.randomUUID() : v.operationId;
        row.supplementId = supplement;
        intakeRepository.save(row);
    }

    public String hash(String target, JsonNode body) {
        try {
            var canonical = json.createObjectNode();
            canonical.put("target", target);
            var payload = (ObjectNode) sorted(body);
            payload.remove("operationId");
            canonical.set("content", payload);
            return HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(canonical)));
        }
        catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode sorted(JsonNode value) {
        if (value.isObject()) {
            var fields = new TreeMap<String, JsonNode>();
            value.properties().forEach(e -> fields.put(e.getKey(), sorted(e.getValue())));
            var node = json.createObjectNode();
            fields.forEach(node::set);
            return node;
        }
        if (value.isArray()) {
            var list = json.createArrayNode();
            value.forEach(n -> list.add(sorted(n)));
            return list;
        }
        return value;
    }

}
