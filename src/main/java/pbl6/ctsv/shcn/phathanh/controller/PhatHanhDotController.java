package pbl6.ctsv.shcn.phathanh.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.phathanh.exception.PhatHanhFailure;
import pbl6.ctsv.shcn.phathanh.service.PhatHanhDotService;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhatHanhDotController {
    private final AuthAccess auth;
    private final PhatHanhDotService service;
    private final DotRequests parser;

    public PhatHanhDotController(AuthAccess auth, PhatHanhDotService service, DotRequests parser) {
        this.auth = auth;
        this.service = service;
        this.parser = parser;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer ") || h.getFirst().length() == 7)
            throw new PhatHanhFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    private ResponseEntity<?> response(Object body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/kiem-tra-phat-hanh")
    public ResponseEntity<?> check(@PathVariable String dotId, HttpServletRequest r) {
        return response(service.check(principal(r), () -> {
            parser.get(r);
            return DotRequests.id(dotId);
        }));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/phat-hanh")
    public ResponseEntity<?> publish(@PathVariable String dotId, HttpServletRequest r) {
        return response(service.publish(principal(r), () -> DotRequests.id(dotId), () -> {
            var n = parser.body(r);
            if (n == null || !n.isObject() || n.size() != 1 || !n.has("expectedVersion"))
                throw DotFailure.invalid("body");
            var v = n.get("expectedVersion");
            if (!v.isTextual())
                throw DotFailure.invalid("expectedVersion");
            try {
                byte[] bytes = Base64.getDecoder().decode(v.textValue());
                if (bytes.length != 8 || !Base64.getEncoder().encodeToString(bytes).equals(v.textValue()))
                    throw DotFailure.invalid("expectedVersion");
                return bytes;
            } catch (IllegalArgumentException e) {
                throw DotFailure.invalid("expectedVersion");
            }
        }));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/tien-do-thong-bao")
    public ResponseEntity<?> progress(@PathVariable String dotId, HttpServletRequest r) {
        return response(service.progress(principal(r), () -> {
            parser.get(r, "maKhoa", "maLop");
            return DotRequests.id(dotId);
        }, () -> filter(r, "maKhoa"), () -> filter(r, "maLop")));
    }

    private static String filter(HttpServletRequest r, String name) {
        String v = r.getParameter(name);
        return v == null ? null : DotRequests.code(v, name);
    }
}
