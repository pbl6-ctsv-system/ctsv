package pbl6.ctsv.mghp.controller.reports;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ReportSnapshot;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.service.reports.ReportsService;

import static pbl6.ctsv.mghp.controller.reports.ReportsHttp.*;
import static pbl6.ctsv.mghp.validator.reports.ReportsParameters.id;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/bao-cao")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReportsController {

    private final AuthAccess auth;

    private final ReportsService service;

    public ReportsController(AuthAccess auth, ReportsService service) {
        this.auth = auth;
        this.service = service;
    }

    @GetMapping(value = "/tong-quan", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> summary(HttpServletRequest r) {
        var snapshot = read(r, false);
        return ok(service.summary(snapshot));
    }

    @GetMapping(value = "/ho-so", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> detail(HttpServletRequest r) {
        var snapshot = read(r, true);
        String q = r.getParameter("q"), hash = r.getParameter("expectedDataHash");
        if (q != null && q.length() > 128)
            throw ReportsProblem.invalid("q");
        if (hash != null && !hash.matches("[0-9a-f]{64}"))
            throw ReportsProblem.invalid("expectedDataHash");
        return ok(service.detail(snapshot, r.getParameter("stage"), r.getParameter("outcome"),
                r.getParameter("policyCode"), q, number(r, "page", 0, 0, Integer.MAX_VALUE),
                number(r, "size", 20, 1, 100), hash));
    }

    public ReportSnapshot read(HttpServletRequest r, boolean detail) {
        var allowed = new HashSet<>(Set.of("view", "academicYear", "semesterId", "roundId", "compareRoundIds"));
        if (detail)
            allowed.addAll(Set.of("stage", "outcome", "policyCode", "q", "page", "size", "expectedDataHash"));
        for (var e : r.getParameterMap().entrySet())
            if (!allowed.contains(e.getKey()) || e.getValue().length != 1)
                throw ReportsProblem.invalid("query");
        if (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null)
            throw ReportsProblem.invalid("body");
        var headers = Collections.list(r.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new ReportsProblem(401, "UNAUTHENTICATED", "request");
        var principal = auth.verifyAccessToken(headers.getFirst().substring(7));
        String view = r.getParameter("view");
        if (view == null)
            throw ReportsProblem.invalid("view");
        var compare = new ArrayList<Long>();
        String ids = r.getParameter("compareRoundIds");
        if (ids != null) {
            for (String id : ids.split(",", -1))
                compare.add(id(id, "compareRoundIds"));
        }
        return service.snapshot(principal, new ReportsFilter(view, r.getParameter("academicYear"),
                id(r.getParameter("semesterId"), "semesterId"), id(r.getParameter("roundId"), "roundId"), compare));
    }

}
