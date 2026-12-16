package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.assignment.DrlAssignmentReader;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.web.DrlRequestHeaders.requireIfMatch;
import static pbl6.ctsv.drl.web.DrlRosterPayload.enumValue;
import static pbl6.ctsv.drl.web.DrlRoundPayload.id;
import static pbl6.ctsv.drl.web.DrlWebRequests.actor;
import static pbl6.ctsv.drl.web.DrlWebRequests.headers;
import static pbl6.ctsv.drl.web.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.web.DrlWebRequests.number;
import static pbl6.ctsv.drl.web.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.web.DrlWebRequests.view;

@RestController
@RequestMapping(value = DrlRoundController.PATH + "/{roundId}", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlAssignmentController {
    private final DrlAssignmentReader reader;
    private final DrlAssignmentCommands commands;
    private final FoundationAuthzPort authz;

    public DrlAssignmentController(DrlAssignmentReader reader, DrlAssignmentCommands commands, FoundationAuthzPort authz) {
        this.reader = reader;
        this.commands = commands;
        this.authz = authz;
    }

    @GetMapping("/phan-cong")
    ResponseEntity<byte[]> overview(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), null, null));
    }

    @GetMapping("/phan-cong/lop/{classRoundId}")
    ResponseEntity<byte[]> classroom(HttpServletRequest request, @PathVariable String roundId,
                                     @PathVariable String classRoundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), id(classRoundId, "classRoundId"), null));
    }

    @GetMapping("/phan-cong/khoa/{facultyRoundId}")
    ResponseEntity<byte[]> faculty(HttpServletRequest request, @PathVariable String roundId,
                                   @PathVariable String facultyRoundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), null, id(facultyRoundId, "facultyRoundId")));
    }

    @GetMapping("/phan-cong/lua-chon")
    ResponseEntity<DrlAssignmentReader.Options> options(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        Role role = enumValue(Role.class, request.getParameter("role"), "role");
        String scope = role == Role.REPRESENTATIVE ? "facultyRoundId" : "classRoundId";
        requireQuery(request, Set.of("role", scope, "keyword", "page", "size"));
        return headers(ResponseEntity.ok()).body(reader.options(actorId, id(roundId, "roundId"), role,
                id(request.getParameter(scope), scope), keyword(request.getParameter("keyword")),
                number(request, "page", 0, 0, Integer.MAX_VALUE), number(request, "size", 20, 1, 100)));
    }

    @PutMapping("/phan-cong/lop/{classRoundId}")
    ResponseEntity<byte[]> saveClass(HttpServletRequest request, @PathVariable String roundId,
                                     @PathVariable String classRoundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        long classroom = id(classRoundId, "classRoundId");
        String tag = requireIfMatch(request);
        var input = DrlAssignmentPayload.classroom(request);
        return view(commands.saveClass(actorId, round, classroom, tag,
                input.leaderStudentId(), input.advisorStaffId(), input.reason()));
    }

    @PutMapping("/phan-cong/khoa/{facultyRoundId}")
    ResponseEntity<byte[]> saveFaculty(HttpServletRequest request, @PathVariable String roundId,
                                       @PathVariable String facultyRoundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        long faculty = id(facultyRoundId, "facultyRoundId");
        String tag = requireIfMatch(request);
        var input = DrlAssignmentPayload.faculty(request);
        return view(commands.saveFaculty(actorId, round, faculty, tag, input.representativeStaffId(), input.reason()));
    }

    @PostMapping("/mo")
    ResponseEntity<byte[]> open(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        long round = id(roundId, "roundId");
        String tag = requireIfMatch(request);
        DrlAssignmentPayload.requireNoBody(request);
        requireQuery(request, Set.of());
        return view(commands.open(actorId, round, tag));
    }

    private long manager(HttpServletRequest request) {
        long actorId = actor(request);
        DrlRoundAccess.requireManage(authz, actorId);
        return actorId;
    }
}
