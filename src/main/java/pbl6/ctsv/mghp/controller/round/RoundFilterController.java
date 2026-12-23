package pbl6.ctsv.mghp.controller.round;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.round.RoundFilterService;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class RoundFilterController {

    private final AuthAccess auth;

    private final RoundFilterService service;

    public RoundFilterController(AuthAccess auth, RoundFilterService service) {
        this.auth = auth;
        this.service = service;
    }

    @GetMapping("/bo-loc-dot-xet")
    public ResponseEntity<?> read(HttpServletRequest request) {
        for (var p : request.getParameterMap().entrySet())
            if (!Set.of("scope", "page", "size").contains(p.getKey()) || p.getValue().length != 1)
                throw IntakeProblem.invalid("query");
        if (request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null)
            throw IntakeProblem.invalid("body");
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        var principal = auth.verifyAccessToken(headers.getFirst().substring(7));
        String scope = Optional.ofNullable(request.getParameter("scope")).orElse("rounds");
        if (!Set.of("rounds", "signing", "reports").contains(scope))
            throw IntakeProblem.invalid("scope");
        int page = page(request.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                size = page(request.getParameter("size"), "size", 20, 1, 100);
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(service.read(principal, scope, page, size));
    }

}
