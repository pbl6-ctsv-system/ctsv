package pbl6.ctsv.drl.controller;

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
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Options;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.enumValue;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlRequestHeaders.requireIfMatch;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.controller.DrlWebRequests.page;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireManager;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.controller.DrlWebRequests.size;
import static pbl6.ctsv.drl.controller.DrlWebRequests.view;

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
        long actorId = DrlWebRequests.requireSavedReader(request, authz);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), null, null));
    }

    @GetMapping("/phan-cong/lop/{classRoundId}")
    ResponseEntity<byte[]> classroom(HttpServletRequest request, @PathVariable String roundId,
                                     @PathVariable String classRoundId) {
        long actorId = DrlWebRequests.requireSavedReader(request, authz);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), id(classRoundId, "classRoundId"), null));
    }

    @GetMapping("/phan-cong/khoa/{facultyRoundId}")
    ResponseEntity<byte[]> faculty(HttpServletRequest request, @PathVariable String roundId,
                                   @PathVariable String facultyRoundId) {
        long actorId = DrlWebRequests.requireSavedReader(request, authz);
        requireQuery(request, Set.of());
        return view(reader.view(actorId, id(roundId, "roundId"), null, id(facultyRoundId, "facultyRoundId")));
    }

    @GetMapping("/phan-cong/lua-chon")
    ResponseEntity<Options> options(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        Role role = enumValue(Role.class, request.getParameter("role"), "role");
        String scope = role == Role.REPRESENTATIVE ? "facultyRoundId" : "classRoundId";
        requireQuery(request, Set.of("role", scope, "keyword", "page", "size", "advisorScope"));
        return headers(ResponseEntity.ok()).body(reader.options(actorId, id(roundId, "roundId"), role,
                id(request.getParameter(scope), scope), DrlRosterPayload.advisorScope(request, role),
                keyword(request.getParameter("keyword")),
                page(request), size(request)));
    }

    @PutMapping("/phan-cong/lop/{classRoundId}")
    ResponseEntity<byte[]> saveClass(HttpServletRequest request, @PathVariable String roundId,
                                     @PathVariable String classRoundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        long classroom = id(classRoundId, "classRoundId");
        String tag = requireIfMatch(request);
        var input = DrlAssignmentPayload.classroom(request);
        return view(commands.saveClass(actorId, round, classroom, tag, input));
    }

    @PutMapping("/phan-cong/khoa/{facultyRoundId}")
    ResponseEntity<byte[]> saveFaculty(HttpServletRequest request, @PathVariable String roundId,
                                       @PathVariable String facultyRoundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        long faculty = id(facultyRoundId, "facultyRoundId");
        String tag = requireIfMatch(request);
        var input = DrlAssignmentPayload.faculty(request);
        return view(commands.saveFaculty(actorId, round, faculty, tag, input));
    }

    @PostMapping("/mo")
    ResponseEntity<byte[]> open(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        long round = id(roundId, "roundId");
        String tag = requireIfMatch(request);
        DrlAssignmentPayload.requireNoBody(request);
        return view(commands.open(actorId, round, tag));
    }
}
