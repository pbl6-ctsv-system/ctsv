package pbl6.ctsv.shcn.lichhop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.MeetingDTO;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import pbl6.ctsv.shcn.lichhop.service.LichHopService;
import pbl6.ctsv.shcn.lichhop.validation.LichHopRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
@RequestMapping("/api/shcn/dot-sinh-hoat/{dotId}")
public class LichHopController {
    private final AuthAccess auth;
    private final LichHopService service;
    private final LichHopRequests parser;

    public LichHopController(AuthAccess auth, LichHopService service, LichHopRequests parser) {
        this.auth = auth;
        this.service = service;
        this.parser = parser;
    }

    private AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new LichHopFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> response(Object body, int status) {
        var result = ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store");
        if (body instanceof MeetingDTO meeting)
            result.eTag("\"" + meeting.version() + "\"");
        return result.body(body);
    }

    @GetMapping("/lich-hop")
    public ResponseEntity<?> list(@PathVariable String dotId, HttpServletRequest request) {
        return response(service.execute(principal(request), false,
                actor -> service.list(actor, LichHopRequests.id(dotId), parser.query(request))), 200);
    }

    @PostMapping("/xep-lich")
    public ResponseEntity<?> start(@PathVariable String dotId, HttpServletRequest request) {
        return response(service.execute(principal(request), true, actor -> service.start(actor,
                LichHopRequests.id(dotId), parser.start(parser.body(request, true)))), 202);
    }

    @PostMapping("/xep-lich/chay-lai-loi")
    public ResponseEntity<?> retry(@PathVariable String dotId, HttpServletRequest request) {
        return response(service.execute(principal(request), true, actor -> service.retry(actor,
                LichHopRequests.id(dotId), parser.retry(parser.body(request, true)))), 202);
    }

    @PutMapping("/lich-hop/{lichHopId}")
    public ResponseEntity<?> manual(@PathVariable String dotId, @PathVariable String lichHopId,
            HttpServletRequest request) {
        return response(service.execute(principal(request), true,
                actor -> service.manual(actor, LichHopRequests.id(dotId), LichHopRequests.id(lichHopId),
                        parser.manual(parser.body(request, false)))),
                200);
    }

    @GetMapping("/phong-trong")
    public ResponseEntity<?> available(@PathVariable String dotId, HttpServletRequest request) {
        return response(service.execute(principal(request), true,
                actor -> service.available(LichHopRequests.id(dotId), parser.lookup(request))), 200);
    }
}
