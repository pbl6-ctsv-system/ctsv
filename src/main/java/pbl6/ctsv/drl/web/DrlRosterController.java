package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.roster.DrlRosterCommands;
import pbl6.ctsv.drl.roster.DrlRosterModels.FilterKind;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterQueries;
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.web.DrlRequestHeaders.requireIdempotencyKey;
import static pbl6.ctsv.drl.web.DrlRosterPayload.enumValue;
import static pbl6.ctsv.drl.web.DrlRosterPayload.queryFilter;
import static pbl6.ctsv.drl.web.DrlRoundPayload.id;
import static pbl6.ctsv.drl.web.DrlWebRequests.actor;
import static pbl6.ctsv.drl.web.DrlWebRequests.headers;
import static pbl6.ctsv.drl.web.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.web.DrlWebRequests.number;
import static pbl6.ctsv.drl.web.DrlWebRequests.requireQuery;

@RestController
@RequestMapping(value = DrlRosterController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlRosterController {
    static final String PATH = DrlRoundController.PATH + "/{roundId}/danh-sach-xet";
    private static final Set<String> PREVIEW_QUERY = Set.of(
            "page", "size", "facultyId", "evaluationClassId", "cohortId", "curriculumType", "keyword");
    private static final Set<String> FILTER_QUERY = Set.of(
            "kind", "page", "size", "facultyId", "evaluationClassId", "cohortId", "curriculumType");

    private final DrlRosterQueries queries;
    private final DrlRosterCommands commands;
    private final FoundationAuthzPort authz;

    public DrlRosterController(DrlRosterQueries queries, DrlRosterCommands commands, FoundationAuthzPort authz) {
        this.queries = queries;
        this.commands = commands;
        this.authz = authz;
    }

    @GetMapping
    ResponseEntity<DrlRosterQueries.Collection<DrlRosterQueries.Ballot>> list(HttpServletRequest request,
                                                                               @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of("page", "size", "facultyId", "evaluationClassId", "keyword"));
        return headers(ResponseEntity.ok()).body(queries.list(actorId, id(roundId, "roundId"), queryFilter(request),
                keyword(request.getParameter("keyword")), page(request), size(request)));
    }

    @GetMapping("/ung-vien")
    ResponseEntity<DrlRosterQueries.Collection<DrlRosterQueries.Candidate>> preview(HttpServletRequest request,
                                                                                    @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, PREVIEW_QUERY);
        return headers(ResponseEntity.ok()).body(queries.preview(actorId, id(roundId, "roundId"), queryFilter(request),
                keyword(request.getParameter("keyword")), page(request), size(request)));
    }

    @GetMapping("/tong-hop-lop")
    ResponseEntity<DrlRosterQueries.Summary> summary(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of("cohortId", "curriculumType"));
        return headers(ResponseEntity.ok()).body(queries.summary(actorId, id(roundId, "roundId"), queryFilter(request)));
    }

    @GetMapping("/bo-loc")
    ResponseEntity<DrlRosterQueries.Collection<DrlRosterQueries.Option>> filters(HttpServletRequest request,
                                                                                @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, FILTER_QUERY);
        FilterKind kind = enumValue(FilterKind.class, request.getParameter("kind"), "kind");
        return headers(ResponseEntity.ok()).body(queries.filters(actorId, id(roundId, "roundId"), kind,
                queryFilter(request), page(request), size(request)));
    }

    @PostMapping("/kiem-tra")
    ResponseEntity<DrlRosterQueries.Check> check(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(queries.check(actorId, id(roundId, "roundId"),
                DrlRosterPayload.check(request)));
    }

    @GetMapping("/lua-chon-phan-cong")
    ResponseEntity<DrlRosterQueries.Collection<DrlRosterQueries.Option>> choices(HttpServletRequest request,
                                                                                @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of("role", "scopeId", "keyword", "page", "size"));
        Role role = enumValue(Role.class, request.getParameter("role"), "role");
        long scopeId = id(request.getParameter("scopeId"), "scopeId");
        return headers(ResponseEntity.ok()).body(queries.choices(actorId, id(roundId, "roundId"), role, scopeId,
                keyword(request.getParameter("keyword")), page(request), size(request)));
    }

    @PostMapping
    ResponseEntity<String> add(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        var saved = commands.add(actorId, id(roundId, "roundId"), requireIdempotencyKey(request),
                DrlRosterPayload.command(request));
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Replayed", Boolean.toString(saved.replayed())).body(saved.body());
    }

    @GetMapping("/bien-nhan")
    ResponseEntity<String> receipt(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON)
                .body(commands.receipt(actorId, id(roundId, "roundId"), requireIdempotencyKey(request)));
    }

    private long manager(HttpServletRequest request) {
        long actorId = actor(request);
        DrlRoundAccess.requireManage(authz, actorId);
        return actorId;
    }

    private static int page(HttpServletRequest request) {
        return number(request, "page", 0, 0, Integer.MAX_VALUE);
    }

    private static int size(HttpServletRequest request) {
        return number(request, "size", 20, 1, 100);
    }
}
