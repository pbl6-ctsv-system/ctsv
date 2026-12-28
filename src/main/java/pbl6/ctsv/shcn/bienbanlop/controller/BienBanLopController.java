package pbl6.ctsv.shcn.bienbanlop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.service.BienBanLopService;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BienBanLopController {
    private final AuthAccess auth;
    private final BienBanLopService service;
    private final BienBanLopRequests requests;

    public BienBanLopController(AuthAccess auth, BienBanLopService service, BienBanLopRequests requests) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new BienBanLopFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> response(Object dto) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(dto);
    }

    @GetMapping("/api/shcn/bien-ban-lop")
    public ResponseEntity<?> list(HttpServletRequest r) {
        return response(service.list(principal(r), () -> requests.query(r)));
    }

    @GetMapping("/api/shcn/bien-ban-lop/theo-lich/{lichHopId}")
    public ResponseEntity<?> get(@PathVariable String lichHopId, HttpServletRequest r) {
        return response(service.get(principal(r), () -> requests.id(lichHopId), () -> requests.get(r)));
    }

    @PutMapping("/api/shcn/bien-ban-lop/theo-lich/{lichHopId}")
    public ResponseEntity<?> save(@PathVariable String lichHopId, HttpServletRequest r) {
        return response(service.save(principal(r), () -> requests.id(lichHopId), () -> requests.body(r)));
    }
}
