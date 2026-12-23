package pbl6.ctsv.mghp.controller.intake;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.service.round.ConfigurationUseCases;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.policy.PolicyRules;
import pbl6.ctsv.mghp.validator.round.RoundRules;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class MghpController {

    private final ConfigurationHttp http;

    private final ConfigurationUseCases useCases;

    public MghpController(ConfigurationHttp http, ConfigurationUseCases useCases) {
        this.http = http;
        this.useCases = useCases;
    }

    @GetMapping("/chinh-sach")
    public Object policies(HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return useCases.catalogList(p);
    }

    @GetMapping("/chinh-sach/{idChinhSach}/phien-ban")
    public Object versions(@PathVariable String idChinhSach, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return useCases.catalogVersions(p, idChinhSach);
    }

    @GetMapping("/phien-ban-chinh-sach/{idPhienBan}")
    public ResponseEntity<?> policy(@PathVariable String idPhienBan, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(useCases.policiesDetail(p, idPhienBan), 200, true, null);
    }

    @PostMapping("/chinh-sach/{idChinhSach}/phien-ban")
    public ResponseEntity<?> createPolicy(@PathVariable String idChinhSach, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, PolicyRules.FIELDS);
        var v = useCases.catalogCreateVersion(p, idChinhSach, n, http.condition(r));
        return http.response(v, 201, true, "/api/ctsv/mghp/quan-ly/chinh-sach/" + idChinhSach + "/phien-ban/"
                + ((Map<?, ?>) v.body()).get("version"));
    }

    @PutMapping("/phien-ban-chinh-sach/{idPhienBan}")
    public ResponseEntity<?> updatePolicy(@PathVariable String idPhienBan, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, PolicyRules.FIELDS);
        return http.response(useCases.retired(p), 200, false, null);
    }

    @PostMapping("/phien-ban-chinh-sach/{idPhienBan}/xac-nhan")
    public ResponseEntity<?> confirm(@PathVariable String idPhienBan, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "evidence");
        return http.response(useCases.retired(p), 200, true, null);
    }

    @GetMapping("/dot-xet")
    public Object rounds(HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r, "semesterId", "roundId", "academicYear", "page", "size");
        var page = ConfigRules.page(r.getParameter("page"), r.getParameter("size"));
        Long s = r.getParameter("semesterId") == null ? null : http.id("semesterId", r.getParameter("semesterId"));
        String year;
        try {
            year = RoundSearch.year(r.getParameter("academicYear"));
        }
        catch (IllegalArgumentException e) {
            throw ConfigFailure.invalid("academicYear");
        }
        Long round = r.getParameter("roundId") == null ? null : http.id("roundId", r.getParameter("roundId"));
        var search = new RoundSearch(year, s, round);
        return useCases.roundList(p, search, page);
    }

    @GetMapping("/dot-xet/{idDotXet}")
    public ResponseEntity<?> round(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        var result = useCases.roundDetail(p, idDotXet);
        return http.response(result.view(), 200, result.management(), null);
    }

    @PostMapping("/dot-xet")
    public ResponseEntity<?> createRound(HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, RoundRules.FIELDS);
        var v = useCases.roundsCreate(p, n);
        return http.response(v, 201, true, "/api/ctsv/mghp/quan-ly/dot-xet/" + ((Map<?, ?>) v.body()).get("id"));
    }

    @PutMapping("/dot-xet/{idDotXet}")
    public ResponseEntity<?> updateRound(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, RoundRules.FIELDS);
        return http.response(useCases.roundsUpdate(p, idDotXet, n, http.condition(r)), 200, false, null);
    }

    @PostMapping("/dot-xet/{idDotXet}/mo")
    public ResponseEntity<?> open(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(useCases.roundsTransition(p, idDotXet, "open", http.condition(r), null), 200, true, null);
    }

    @PostMapping("/dot-xet/{idDotXet}/dong-nhan-ho-so")
    public ResponseEntity<?> close(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        return transition(idDotXet, r, "close");
    }

    @PostMapping("/dot-xet/{idDotXet}/hoan-tat")
    public ResponseEntity<?> complete(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        return transition(idDotXet, r, "complete");
    }

    public ResponseEntity<?> transition(String id, HttpServletRequest r, String action) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "reason");
        String reason = ConfigRules.text(n, "reason", 4000, true);
        return http.response(useCases.roundsTransition(p, id, action, http.condition(r), reason), 200, true, null);
    }

    @PutMapping("/dot-xet/{idDotXet}/lich-trinh")
    public ResponseEntity<?> schedule(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "schedule,reason");
        return http.response(useCases.timelineUpdate(p, idDotXet, n, http.condition(r)), 200, false, null);
    }

    @PostMapping("/dot-xet/{idDotXet}/gia-han-nhan-ho-so")
    public ResponseEntity<?> extend(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "submissionDeadline,reason");
        return http.response(useCases.timelineExtend(p, idDotXet, n, http.condition(r)), 200, true, null);
    }

    @GetMapping("/dot-xet/{idDotXet}/dong-xet")
    public ResponseEntity<?> reviewContext(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r, "semesterId");
        long semester = http.id("semesterId", r.getParameter("semesterId"));
        return http.response(useCases.reviewContext(p, idDotXet, semester), 200, true, null);
    }

    @PostMapping("/dot-xet/{idDotXet}/dong-xet")
    public ResponseEntity<?> closeReview(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "semesterId,reason");
        long semester = http.id("semesterId", ConfigRules.text(n, "semesterId", 19, true));
        String reason = ConfigRules.text(n, "reason", 4000, true);
        return http.response(useCases.closeReview(p, idDotXet, semester, reason, http.condition(r)), 200, true, null);
    }

    @GetMapping("/dot-xet/{idDotXet}/lich-trinh/lich-su")
    public ResponseEntity<?> timelineHistory(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r, "page", "size");
        var page = ConfigRules.page(r.getParameter("page"), r.getParameter("size"));
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(useCases.timelineHistory(p, idDotXet, page));
    }

    @GetMapping("/dot-xet/{idDotXet}/tien-do")
    public ResponseEntity<?> progress(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.timelineProgress(p, idDotXet));
    }

    @GetMapping("/dot-xet/{idDotXet}/chot-ho-so-online")
    public ResponseEntity<?> onlineContext(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r, "semesterId");
        long semester = http.id("semesterId", r.getParameter("semesterId"));
        return http.response(useCases.timelineOnlinePreflight(p, idDotXet, semester), 200, true, null);
    }

    @PostMapping("/dot-xet/{idDotXet}/chot-ho-so-online")
    public ResponseEntity<?> closeOnline(@PathVariable String idDotXet, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "semesterId,reason");
        long semester = http.id("semesterId", ConfigRules.text(n, "semesterId", 19, true));
        String reason = ConfigRules.text(n, "reason", 4000, true);
        return http.response(useCases.timelineCloseOnline(p, idDotXet, semester, reason, http.condition(r)), 200, true,
                null);
    }

}
