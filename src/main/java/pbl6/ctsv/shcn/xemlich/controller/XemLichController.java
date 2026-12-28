package pbl6.ctsv.shcn.xemlich.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import pbl6.ctsv.shcn.xemlich.service.XemLichService;
import pbl6.ctsv.shcn.xemlich.validation.XemLichRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class XemLichController {
    private final AuthAccess auth;
    private final XemLichService service;
    private final XemLichRequests parser;

    public XemLichController(AuthAccess auth, XemLichService service, XemLichRequests parser) {
        this.auth = auth;
        this.service = service;
        this.parser = parser;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer ") || h.getFirst().length() == 7)
            throw new XemLichFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    private ResponseEntity<?> response(Object body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @GetMapping("/api/shcn/lich-cua-toi")
    public ResponseEntity<?> list(HttpServletRequest r) {
        return response(service.list(principal(r), () -> parser.query(r)));
    }

    @GetMapping("/api/shcn/lich-cua-toi/quyen")
    public ResponseEntity<?> permissions(HttpServletRequest r) {
        return response(service.permissions(principal(r), () -> parser.get(r)));
    }
}
