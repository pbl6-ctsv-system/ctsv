package pbl6.ctsv.shcn.baocaokhoa.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningService;
import pbl6.ctsv.shcn.baocaokhoa.validation.*;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
@RequestMapping("/api/shcn/bao-cao-khoa/{id}")
public class BaoCaoKhoaSigningController {
    private final AuthAccess auth;
    private final BaoCaoKhoaSigningService service;
    private final BaoCaoKhoaSigningRequests requests;
    private final BaoCaoKhoaRequests ids;

    public BaoCaoKhoaSigningController(AuthAccess auth, BaoCaoKhoaSigningService service,
            BaoCaoKhoaSigningRequests requests, BaoCaoKhoaRequests ids) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
        this.ids = ids;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new BaoCaoKhoaFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> response(int status, Object body) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @PostMapping("/xem-truoc-pdf")
    public ResponseEntity<?> preview(@PathVariable String id, HttpServletRequest r) {
        return response(200, service.preview(principal(r), ids.id(id), () -> requests.version(r)));
    }

    @PostMapping("/thu-ky-ky")
    public ResponseEntity<?> first(@PathVariable String id, HttpServletRequest r) {
        return response(202, service.sign(principal(r), ids.id(id), 1, () -> requests.sign(r)));
    }

    @PostMapping("/truong-khoa-ky")
    public ResponseEntity<?> second(@PathVariable String id, HttpServletRequest r) {
        return response(202, service.sign(principal(r), ids.id(id), 2, () -> requests.sign(r)));
    }

    @GetMapping("/ho-so-ky")
    public ResponseEntity<?> get(@PathVariable String id, HttpServletRequest r) {
        return response(200, service.get(principal(r), ids.id(id), () -> requests.get(r)));
    }

    @PostMapping("/doi-soat-ky")
    public ResponseEntity<?> reconcile(@PathVariable String id, HttpServletRequest r) {
        return response(202, service.reconcile(principal(r), ids.id(id), () -> requests.version(r)));
    }
}
