package pbl6.ctsv.shcn.baocaokhoa.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaService;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BaoCaoKhoaController {
    private final AuthAccess auth;
    private final BaoCaoKhoaService service;
    private final BaoCaoKhoaRequests requests;

    public BaoCaoKhoaController(AuthAccess auth, BaoCaoKhoaService service, BaoCaoKhoaRequests requests) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new BaoCaoKhoaFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> ok(Object body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @GetMapping("/api/shcn/bao-cao-khoa/ngu-canh")
    public ResponseEntity<?> contexts(HttpServletRequest r) {
        return ok(service.contexts(principal(r), () -> requests.get(r)));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa/tien-do")
    public ResponseEntity<?> progress(@PathVariable String dotId, HttpServletRequest r) {
        return ok(service.progress(principal(r), () -> requests.id(dotId), () -> requests.facultyQuery(r)));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa")
    public ResponseEntity<?> get(@PathVariable String dotId, HttpServletRequest r) {
        return ok(service.get(principal(r), () -> requests.id(dotId), () -> requests.facultyQuery(r)));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/bao-cao-khoa")
    public ResponseEntity<?> create(@PathVariable String dotId, HttpServletRequest r) {
        var saved = service.create(principal(r), () -> requests.id(dotId), () -> requests.create(r));
        String location = "/api/shcn/dot-sinh-hoat/" + saved.dotId() + "/bao-cao-khoa?maKhoa="
                + java.net.URLEncoder.encode(saved.maKhoa(), java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.created(URI.create(location))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(saved);
    }

    @PutMapping("/api/shcn/bao-cao-khoa/{id}")
    public ResponseEntity<?> update(@PathVariable String id, HttpServletRequest r) {
        return ok(service.update(principal(r), () -> requests.id(id), () -> requests.update(r)));
    }

    @GetMapping({ "/api/shcn/bao-cao-khoa/{id}/kien-nghi", "/api/shcn/bao-cao-khoa/{id}/kien-nghi-goc" })
    public ResponseEntity<?> originals(@PathVariable String id, HttpServletRequest r) {
        return ok(service.originals(principal(r), () -> requests.id(id), () -> requests.get(r)));
    }

    @PatchMapping("/api/shcn/bao-cao-khoa/{id}/kien-nghi")
    public ResponseEntity<?> select(@PathVariable String id, HttpServletRequest r) {
        return ok(service.select(principal(r), () -> requests.id(id), () -> requests.select(r)));
    }
}
