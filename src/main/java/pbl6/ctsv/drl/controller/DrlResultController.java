package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.results.DrlResults.*;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlWebRequests.*;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;

@RestController
@RequestMapping(value = "/api/ctsv/drl", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlResultController {
    private static final String TERMS = "/quan-ly/ket-qua/hoc-ky";
    private static final String FACULTY = "/don-vi/lop-dot/{classRoundId}/phieu";
    private static final Set<String> PAGING = Set.of("page", "size");
    private final DrlResultService results;
    private final DrlProgressService progress;

    public DrlResultController(DrlResultService results, DrlProgressService progress) {
        this.results = results;
        this.progress = progress;
    }

    @GetMapping(TERMS)
    ResponseEntity<Page<Semester>> semesters(HttpServletRequest request) {
        requireQuery(request, PAGING);
        return headers(ResponseEntity.ok()).body(results.semesters(actor(request), page(request), size(request)));
    }

    @GetMapping(TERMS + "/{semesterId}")
    ResponseEntity<Page<SemesterResult>> semester(HttpServletRequest request, @PathVariable String semesterId) {
        requireQuery(request, Set.of("page", "size", "keyword", "facultyId", "classId", "roundId", "rating"));
        var query = new DrlResultService.Query(request.getParameter("keyword"),
                optional(request.getParameter("facultyId"), "facultyId"), optional(request.getParameter("classId"), "classId"),
                optional(request.getParameter("roundId"), "roundId"), request.getParameter("rating"));
        return headers(ResponseEntity.ok()).body(results.semester(actor(request), id(semesterId, "semesterId"),
                page(request), size(request), query));
    }

    @GetMapping(TERMS + "/{semesterId}/thong-ke")
    ResponseEntity<Statistics> statistics(HttpServletRequest request, @PathVariable String semesterId) {
        requireQuery(request, Set.of("roundId"));
        return headers(ResponseEntity.ok()).body(results.statistics(actor(request), id(semesterId, "semesterId"),
                optional(request.getParameter("roundId"), "roundId")));
    }

    @GetMapping("/don-vi/dot")
    ResponseEntity<Page<FacultyRound>> facultyRounds(HttpServletRequest request) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(progress.rounds(identity(request)));
    }

    @GetMapping({"/don-vi/tien-do", "/quan-ly/dot/{roundId}/tien-do"})
    ResponseEntity<Page<Progress>> progress(HttpServletRequest request, @PathVariable(required = false) String roundId) {
        if (roundId == null && request.getParameter("roundId") != null) {
            requireQuery(request, Set.of("page", "size", "facultyRoundId", "classRoundId", "roundId"));
            return headers(ResponseEntity.ok()).body(progress.unitProgress(identity(request), id(request.getParameter("roundId"), "roundId"),
                    optional(request.getParameter("facultyRoundId"), "facultyRoundId"),
                    optional(request.getParameter("classRoundId"), "classRoundId"), page(request), size(request)));
        }
        requireQuery(request, Set.of("page", "size", "facultyRoundId", "classRoundId"));
        return headers(ResponseEntity.ok()).body(progress.progress(identity(request), optional(roundId, "roundId"),
                optional(request.getParameter("facultyRoundId"), "facultyRoundId"),
                optional(request.getParameter("classRoundId"), "classRoundId"), page(request), size(request)));
    }

    @GetMapping(FACULTY)
    ResponseEntity<Page<Result>> faculty(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, PAGING);
        return headers(ResponseEntity.ok()).body(results.facultyResults(identity(request), id(classRoundId, "classRoundId"),
                page(request), size(request)));
    }

    @GetMapping({FACULTY + "/{ballotId}", "/quan-ly/dot/{roundId}/lop/{classRoundId}/phieu/{ballotId}/chi-tiet"})
    ResponseEntity<Detail> detail(HttpServletRequest request, @PathVariable(required = false) String roundId,
            @PathVariable String classRoundId, @PathVariable String ballotId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(results.detail(identity(request), optional(roundId, "roundId"),
                id(classRoundId, "classRoundId"), id(ballotId, "ballotId")));
    }

    private static Long optional(String value, String field) {
        return value == null ? null : id(value, field);
    }

    private static UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request)
                .orElseThrow(() -> DrlProblem.publicFailure(403, "PERMISSION_DENIED"));
    }
}
