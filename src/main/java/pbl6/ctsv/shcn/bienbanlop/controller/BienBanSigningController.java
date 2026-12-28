package pbl6.ctsv.shcn.bienbanlop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningService;
import pbl6.ctsv.shcn.bienbanlop.validation.*;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
@RequestMapping("/api/shcn/bien-ban-lop/{id}")
public class BienBanSigningController {
    private final AuthAccess auth;
    private final BienBanSigningService service;
    private final BienBanSigningRequests requests;
    private final BienBanLopRequests ids;

    public BienBanSigningController(AuthAccess auth, BienBanSigningService service,
            BienBanSigningRequests requests, BienBanLopRequests ids) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
        this.ids = ids;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new BienBanLopFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> response(int status, Object body) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @PostMapping("/xem-truoc-pdf")
    public ResponseEntity<?> preview(@PathVariable String id, HttpServletRequest r) {
        return response(200, service.preview(principal(r), ids.id(id), () -> requests.version(r)));
    }

    @PostMapping("/lop-truong-ky")
    public ResponseEntity<?> first(@PathVariable String id, HttpServletRequest r) {
        return response(202, service.sign(principal(r), ids.id(id), 1, () -> requests.sign(r)));
    }

    @PostMapping("/gvcn-ky")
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
