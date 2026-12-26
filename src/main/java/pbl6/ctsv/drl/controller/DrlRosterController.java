package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.FilterKind;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.dto.roster.DrlRosterIndex;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Operation;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Ballot;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Candidate;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Collection;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Option;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Summary;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.roster.DrlRosterCommands;
import pbl6.ctsv.drl.service.roster.DrlRosterQueries;
import pbl6.ctsv.drl.service.roster.DrlSavedRosterReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.enumValue;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlRequestHeaders.requireIdempotencyKey;
import static pbl6.ctsv.drl.controller.DrlRosterPayload.queryFilter;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.controller.DrlWebRequests.page;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireManager;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.controller.DrlWebRequests.size;

@RestController
@RequestMapping(value = DrlRosterController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlRosterController {
    static final String PATH = DrlRoundController.PATH + "/{roundId}/danh-sach-xet";
    private static final Set<String> PREVIEW_QUERY = Set.of(
            "page", "size", "facultyId", "evaluationClassId", "cohortId", "curriculumType", "classType", "keyword");
    private static final Set<String> FILTER_QUERY = Set.of(
            "kind", "page", "size", "facultyId", "evaluationClassId", "cohortId", "curriculumType", "classType");

    private final DrlSavedRosterReader savedRoster;
    private final DrlRosterQueries queries;
    private final DrlRosterCommands commands;
    private final FoundationAuthzPort authz;

    public DrlRosterController(DrlSavedRosterReader savedRoster, DrlRosterQueries queries,
                               DrlRosterCommands commands, FoundationAuthzPort authz) {
        this.savedRoster = savedRoster;
        this.queries = queries;
        this.commands = commands;
        this.authz = authz;
    }

    @GetMapping
    ResponseEntity<Collection<Ballot>> list(HttpServletRequest request,
                                                                 @PathVariable String roundId) {
        long actorId = DrlWebRequests.requireSavedReader(request, authz);
        requireQuery(request, Set.of("page", "size", "facultyId", "evaluationClassId", "keyword", "studentOnly"));
        String studentOnly = request.getParameter("studentOnly");
        if (studentOnly != null && !"true".equals(studentOnly) && !"false".equals(studentOnly)) {
            throw DrlProblem.invalidField("studentOnly", "Giá trị phải là true hoặc false.");
        }
        return headers(ResponseEntity.ok()).body(savedRoster.list(actorId, id(roundId, "roundId"), queryFilter(request),
                keyword(request.getParameter("keyword")), "true".equals(studentOnly), page(request), size(request)));
    }

    @GetMapping("/ung-vien")
    ResponseEntity<Collection<Candidate>> preview(HttpServletRequest request,
                                                                   @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, PREVIEW_QUERY);
        return headers(ResponseEntity.ok()).body(queries.preview(actorId, id(roundId, "roundId"), queryFilter(request),
                keyword(request.getParameter("keyword")), page(request), size(request)));
    }

    @GetMapping("/tong-hop")
    ResponseEntity<DrlRosterIndex> savedSummary(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = DrlWebRequests.requireSavedReader(request, authz);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(savedRoster.summary(actorId, id(roundId, "roundId")));
    }

    @GetMapping(value = "/tong-hop-lop", params = "compact=true")
    ResponseEntity<DrlRosterIndex> compact(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of("compact"));
        return headers(ResponseEntity.ok()).body(queries.compact(actorId, id(roundId, "roundId")));
    }

    @GetMapping("/tong-hop-lop")
    ResponseEntity<Summary> summary(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of("cohortId", "curriculumType", "classType"));
        return headers(ResponseEntity.ok()).body(queries.summary(actorId, id(roundId, "roundId"), queryFilter(request)));
    }

    @GetMapping("/bo-loc")
    ResponseEntity<Collection<Option>> filters(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, FILTER_QUERY);
        FilterKind kind = enumValue(FilterKind.class, request.getParameter("kind"), "kind");
        return headers(ResponseEntity.ok()).body(queries.filters(actorId, id(roundId, "roundId"), kind,
                queryFilter(request), page(request), size(request)));
    }

    @PostMapping("/kiem-tra")
    ResponseEntity<?> check(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        var body = DrlRosterPayload.read(request);
        if (body.has("addStudentIds") || body.has("removeBallotIds")) {
            return headers(ResponseEntity.ok()).body(commands.previewEdit(actorId, round,
                    DrlRosterPayload.edit(body, false)));
        }
        return headers(ResponseEntity.ok()).body(queries.check(actorId, round, DrlRosterPayload.check(body)));
    }

    @GetMapping("/lua-chon-phan-cong")
    ResponseEntity<Collection<Option>> choices(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of("role", "scopeId", "advisorScope", "keyword", "page", "size"));
        Role role = enumValue(Role.class, request.getParameter("role"), "role");
        long scopeId = id(request.getParameter("scopeId"), "scopeId");
        return headers(ResponseEntity.ok()).body(queries.choices(actorId, id(roundId, "roundId"), role, scopeId,
                DrlRosterPayload.advisorScope(request, role), keyword(request.getParameter("keyword")),
                page(request), size(request)));
    }

    @PostMapping
    ResponseEntity<String> add(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        var saved = commands.add(actorId, id(roundId, "roundId"), requireIdempotencyKey(request),
                DrlRosterPayload.command(request));
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Replayed", Boolean.toString(saved.replayed())).body(saved.body());
    }

    @PatchMapping
    ResponseEntity<String> edit(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        var key = requireIdempotencyKey(request);
        var body = DrlRosterPayload.read(request);
        var saved = commands.edit(actorId, round, key, DrlRosterPayload.changeToken(body),
                DrlRosterPayload.edit(body, true));
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Replayed", Boolean.toString(saved.replayed())).body(saved.body());
    }

    @GetMapping("/bien-nhan")
    ResponseEntity<String> receipt(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of("operation"));
        long round = id(roundId, "roundId");
        var key = requireIdempotencyKey(request);
        String operation = request.getParameter("operation");
        String body = operation == null ? commands.receipt(actorId, round, key)
                : commands.receipt(actorId, round, key,
                        enumValue(Operation.class, operation, "operation"));
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }
}
