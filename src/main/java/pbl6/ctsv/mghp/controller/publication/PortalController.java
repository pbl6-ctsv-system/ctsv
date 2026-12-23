package pbl6.ctsv.mghp.controller.publication;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.publication.PortalUseCases;

@RestController
@RequestMapping("/api/ctsv/mghp/ca-nhan/cong-sinh-vien")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PortalController {

    public final AuthAccess auth;

    private final PortalUseCases useCases;

    public PortalController(AuthAccess auth, PortalUseCases useCases) {
        this.auth = auth;

        this.useCases = useCases;
    }

    @GetMapping("/thong-tin")
    public ResponseEntity<?> profile(HttpServletRequest req) {
        PublicationHttp.query(req);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.profile(principal(req)));
    }

    @GetMapping("/ket-qua-mghp")
    public ResponseEntity<?> results(HttpServletRequest req) {
        PublicationHttp.query(req, "semester");
        String semester = req.getParameter("semester");
        if (semester != null && (semester.isBlank() || semester.length() > 128))
            throw IntakeProblem.invalid("semester");
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(useCases.results(principal(req), semester));
    }

    public AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

}
