package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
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
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.drl.round.DrlRoundChanges;
import pbl6.ctsv.drl.round.DrlRoundCreate;
import pbl6.ctsv.drl.round.DrlRoundReader;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.optionalId;
import static pbl6.ctsv.drl.web.DrlWebRequests.actor;
import static pbl6.ctsv.drl.web.DrlWebRequests.headers;
import static pbl6.ctsv.drl.web.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.web.DrlWebRequests.page;
import static pbl6.ctsv.drl.web.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.web.DrlWebRequests.size;
import static pbl6.ctsv.drl.web.DrlWebRequests.view;

@RestController
@RequestMapping(value = DrlRoundController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlRoundController {
    static final String PATH = "/api/ctsv/drl/quan-ly/dot";

    public record Receipt(String roundId) {}

    private final DrlRoundCreate commands;
    private final DrlRoundReader reader;
    private final DrlRoundChanges changes;
    private final FoundationAuthzPort authz;

    public DrlRoundController(DrlRoundCreate commands, DrlRoundReader reader, DrlRoundChanges changes,
                              FoundationAuthzPort authz) {
        this.commands = commands;
        this.reader = reader;
        this.changes = changes;
        this.authz = authz;
    }

    @GetMapping
    ResponseEntity<DrlRoundReader.Collection<?>> list(HttpServletRequest request) {
        long actorId = actor(request);
        DrlRoundAccess.readPermissions(authz, actorId);
        requireQuery(request, Set.of("page", "size", "semesterId", "status"));
        return headers(ResponseEntity.ok()).body(reader.list(actorId, page(request), size(request),
                optionalId(request.getParameter("semesterId"), "semesterId"), status(request.getParameter("status"))));
    }

    @GetMapping("/hoc-ky")
    ResponseEntity<DrlRoundReader.Collection<?>> semesters(HttpServletRequest request) {
        long actorId = manager(request);
        requireQuery(request, Set.of("page", "size", "keyword"));
        return headers(ResponseEntity.ok()).body(reader.semesters(actorId, page(request), size(request),
                keyword(request.getParameter("keyword"))));
    }

    @GetMapping("/{roundId}")
    ResponseEntity<byte[]> detail(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = actor(request);
        DrlRoundAccess.readPermissions(authz, actorId);
        requireQuery(request, Set.of());
        return view(reader.detail(actorId, id(roundId, "roundId")));
    }

    @PostMapping
    ResponseEntity<Receipt> create(HttpServletRequest request) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        var key = DrlRequestHeaders.requireIdempotencyKey(request);
        var saved = commands.create(actorId, key, DrlRoundPayload.create(request));
        return headers(ResponseEntity.created(URI.create(PATH + "/" + saved.roundId())))
                .header("Idempotency-Replayed", Boolean.toString(saved.replayed()))
                .body(new Receipt(saved.roundId()));
    }

    @PatchMapping("/{roundId}/lich")
    ResponseEntity<byte[]> patchSchedule(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(changes.patchSchedule(actorId, id(roundId, "roundId"), DrlRequestHeaders.requireIfMatch(request),
                DrlRoundPayload.editSchedule(request)));
    }

    @GetMapping("/{roundId}/han-tu-danh-gia")
    ResponseEntity<DrlRoundReader.Collection<?>> deadlines(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = manager(request);
        requireQuery(request, Set.of("page", "size", "classRoundId", "studentId"));
        return headers(ResponseEntity.ok()).body(reader.deadlines(actorId, id(roundId, "roundId"),
                page(request), size(request), optionalId(request.getParameter("classRoundId"), "classRoundId"),
                optionalId(request.getParameter("studentId"), "studentId")));
    }

    @GetMapping("/{roundId}/phieu/{ballotId}/han-tu-danh-gia")
    ResponseEntity<byte[]> deadline(HttpServletRequest request, @PathVariable String roundId,
                                    @PathVariable String ballotId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(reader.deadline(actorId, id(roundId, "roundId"), id(ballotId, "ballotId")));
    }

    @PatchMapping("/{roundId}/phieu/{ballotId}/han-tu-danh-gia")
    ResponseEntity<byte[]> patchDeadline(HttpServletRequest request, @PathVariable String roundId,
                                         @PathVariable String ballotId) {
        long actorId = manager(request);
        requireQuery(request, Set.of());
        return view(changes.patchDeadline(actorId, id(roundId, "roundId"), id(ballotId, "ballotId"),
                DrlRequestHeaders.requireIfMatch(request), DrlRoundPayload.editDeadline(request)));
    }

    private long manager(HttpServletRequest request) {
        long actorId = actor(request);
        DrlAccess.requireManage(authz, actorId);
        return actorId;
    }

    private static RoundStatus status(String value) {
        if (value == null) {
            return null;
        }
        try {
            return RoundStatus.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            throw invalidField("status", "Trạng thái đợt không hợp lệ.");
        }
    }
}
