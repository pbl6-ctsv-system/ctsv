package pbl6.ctsv.mghp.controller.reports;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport;
import pbl6.ctsv.mghp.mapper.reports.ApplicationExportWorkbook;
import pbl6.ctsv.mghp.service.reports.ApplicationExportService;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/bao-cao/danh-sach-ho-so")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ApplicationExportController {

    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final AuthAccess auth;

    private final ApplicationExportService service;

    public ApplicationExportController(AuthAccess auth, ApplicationExportService service) {
        this.auth = auth;
        this.service = service;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new ReportsProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private void query(HttpServletRequest r, Set<String> allowed) {
        for (var e : r.getParameterMap().entrySet())
            if (!allowed.contains(e.getKey()) || e.getValue().length != 1)
                throw ReportsProblem.invalid("query");
        if (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null)
            throw ReportsProblem.invalid("body");
    }

    @GetMapping(value = "/tuy-chon", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> options(HttpServletRequest r) {
        query(r, Set.of());
        return ReportsHttp.ok(service.options(principal(r)));
    }

    @GetMapping(produces = { MediaType.APPLICATION_JSON_VALUE, XLSX })
    public ResponseEntity<?> list(HttpServletRequest r) {
        query(r, Set.of("semesterIds", "roundIds", "policyCodes", "states", "page", "size", "expectedDataHash"));
        var p = principal(r);
        var filter = ApplicationExport.Filter.parse(r.getParameter("semesterIds"), r.getParameter("policyCodes"),
                r.getParameter("states"), r.getParameter("roundIds"));
        String accept = r.getHeader("Accept");
        boolean excel = accept != null && accept.contains(XLSX) && !accept.contains(MediaType.APPLICATION_JSON_VALUE);
        if (excel && (r.getParameter("page") != null || r.getParameter("size") != null))
            throw ReportsProblem.invalid("page");
        int page = ReportsHttp.number(r, "page", 0, 0, Integer.MAX_VALUE),
                size = ReportsHttp.number(r, "size", 20, 1, 100);
        String expected = r.getParameter("expectedDataHash");
        if (expected != null && !expected.matches("[0-9a-f]{64}") || excel && expected == null)
            throw ReportsProblem.invalid("expectedDataHash");
        var data = service.read(p, filter);
        if (expected != null)
            data.requireHash(expected);
        if (!excel)
            return ReportsHttp.ok(data.json(page, size));
        if (data.rows().isEmpty())
            throw ReportsProblem.invalid("filters");
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(XLSX))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment()
                        .filename("Danh-sach-ho-so-MGHP.xlsx", StandardCharsets.UTF_8)
                        .build()
                        .toString())
            .body(ApplicationExportWorkbook.write(data));
    }

}
