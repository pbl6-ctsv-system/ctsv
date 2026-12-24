package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.BulkDeadlineResult;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Collection;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.DeadlineDetail;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Receipt;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.RoundItem;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.SemesterItem;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.round.DrlRoundAccess;
import pbl6.ctsv.drl.service.round.DrlRoundChanges;
import pbl6.ctsv.drl.service.round.DrlRoundCreate;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.enumValue;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.optionalId;
import static pbl6.ctsv.drl.controller.DrlWebRequests.actor;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.keyword;
import static pbl6.ctsv.drl.controller.DrlWebRequests.page;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireManager;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.controller.DrlWebRequests.size;
import static pbl6.ctsv.drl.controller.DrlWebRequests.view;

@RestController
@RequestMapping(value = DrlRoundController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlRoundController {
    static final String PATH = "/api/ctsv/drl/quan-ly/dot";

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
    ResponseEntity<Collection<RoundItem>> list(HttpServletRequest request) {
        long actorId = actor(request);
        DrlRoundAccess.readPermissions(authz, actorId);
        requireQuery(request, Set.of("page", "size", "semesterId", "academicYear", "semesterHalf", "status"));
        String statusParam = request.getParameter("status");
        RoundStatus status = statusParam == null ? null : enumValue(RoundStatus.class, statusParam, "status");
        String year = request.getParameter("academicYear");
        String half = request.getParameter("semesterHalf");
        if (year != null && !year.matches("20[0-9]{2}")) {
            throw DrlProblem.invalidField("academicYear", "Năm học phải là năm bắt đầu gồm bốn chữ số.");
        }
        if (half != null && !half.matches("[12]")) {
            throw DrlProblem.invalidField("semesterHalf", "Chỉ chọn học kỳ I hoặc học kỳ II.");
        }
        return headers(ResponseEntity.ok()).body(reader.list(actorId, page(request), size(request),
                optionalId(request.getParameter("semesterId"), "semesterId"), status,
                year == null ? null : Integer.valueOf(year), half == null ? null : Integer.valueOf(half)));
    }

    @GetMapping("/hoc-ky")
    ResponseEntity<Collection<SemesterItem>> semesters(HttpServletRequest request) {
        long actorId = requireManager(request, authz);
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
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        var key = DrlRequestHeaders.requireIdempotencyKey(request);
        var saved = commands.create(actorId, key, DrlRoundPayload.create(request));
        return headers(ResponseEntity.created(URI.create(PATH + "/" + saved.roundId())))
                .header("Idempotency-Replayed", Boolean.toString(saved.replayed()))
                .body(new Receipt(saved.roundId()));
    }

    @PatchMapping("/{roundId}/lich")
    ResponseEntity<byte[]> patchSchedule(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        return view(changes.patchSchedule(actorId, id(roundId, "roundId"), DrlRequestHeaders.requireIfMatch(request),
                DrlRoundPayload.editSchedule(request)));
    }

    @PatchMapping("/{roundId}")
    ResponseEntity<byte[]> patchDraft(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        return view(changes.patchSchedule(actorId, id(roundId, "roundId"), DrlRequestHeaders.requireIfMatch(request),
                DrlRoundPayload.editDraft(request)));
    }

    @DeleteMapping("/{roundId}")
    ResponseEntity<Void> deleteDraft(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        changes.deleteDraft(actorId, id(roundId, "roundId"), DrlRequestHeaders.requireIfMatch(request),
                DrlRoundPayload.deletionReason(request));
        return headers(ResponseEntity.status(HttpStatus.NO_CONTENT)).build();
    }

    @PostMapping("/{roundId}/han-tu-danh-gia/kiem-tra")
    ResponseEntity<BulkDeadlineResult> previewDeadlines(HttpServletRequest request, @PathVariable String roundId) {
        return bulkDeadlines(request, roundId, false);
    }

    @PatchMapping("/{roundId}/han-tu-danh-gia")
    ResponseEntity<BulkDeadlineResult> extendDeadlines(HttpServletRequest request, @PathVariable String roundId) {
        return bulkDeadlines(request, roundId, true);
    }

    private ResponseEntity<BulkDeadlineResult> bulkDeadlines(HttpServletRequest request, String roundId, boolean apply) {
        long actor = requireManager(request, authz);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(changes.bulkDeadlines(actor, id(roundId, "roundId"),
                DrlRoundPayload.bulkDeadline(request), apply));
    }

    @GetMapping("/{roundId}/han-tu-danh-gia")
    ResponseEntity<Collection<DeadlineDetail>> deadlines(HttpServletRequest request, @PathVariable String roundId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of("page", "size", "classRoundId", "studentId"));
        return headers(ResponseEntity.ok()).body(reader.deadlines(actorId, id(roundId, "roundId"),
                page(request), size(request), optionalId(request.getParameter("classRoundId"), "classRoundId"),
                optionalId(request.getParameter("studentId"), "studentId")));
    }

    @GetMapping("/{roundId}/phieu/{ballotId}/han-tu-danh-gia")
    ResponseEntity<DeadlineDetail> deadline(HttpServletRequest request, @PathVariable String roundId,
                                            @PathVariable String ballotId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(reader.deadline(actorId, id(roundId, "roundId"), id(ballotId, "ballotId")));
    }

    @PatchMapping("/{roundId}/phieu/{ballotId}/han-tu-danh-gia")
    ResponseEntity<DeadlineDetail> patchDeadline(HttpServletRequest request, @PathVariable String roundId,
                                                 @PathVariable String ballotId) {
        long actorId = requireManager(request, authz);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(changes.patchDeadline(actorId, id(roundId, "roundId"),
                id(ballotId, "ballotId"), DrlRoundPayload.editDeadline(request)));
    }
}
