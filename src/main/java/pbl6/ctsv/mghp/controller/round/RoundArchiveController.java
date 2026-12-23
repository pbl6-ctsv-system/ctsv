package pbl6.ctsv.mghp.controller.round;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.controller.publication.PublicationHttp;
import pbl6.ctsv.mghp.service.round.RoundArchiveReads;
import pbl6.ctsv.mghp.service.round.RoundArchiveUseCases;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/dot-xet/{round}/luu-tru")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class RoundArchiveController {

    public final AuthAccess auth;

    public final RoundArchiveReads reads;

    private final RoundArchiveUseCases useCases;

    public RoundArchiveController(AuthAccess auth, RoundArchiveReads reads, RoundArchiveUseCases useCases) {
        this.auth = auth;

        this.reads = reads;
        this.useCases = useCases;

    }

    public ResponseEntity<?> read(HttpServletRequest r, Supplier<Object> work) {
        var h = Collections.list(r.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        var principal = auth.verifyAccessToken(h.getFirst().substring(7));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.read(principal, work));
    }

    @GetMapping
    public Object context(@PathVariable String round, HttpServletRequest r) {
        PublicationHttp.query(r);
        return read(r, () -> reads.context(id(round, "roundId")));
    }

    @GetMapping("/ho-so")
    public Object applications(@PathVariable String round, HttpServletRequest r) {
        PublicationHttp.query(r, "status", "policyCode", "q", "page", "size");
        return read(r,
                () -> reads.applications(id(round, "roundId"), Objects.toString(r.getParameter("status"), "all"),
                        r.getParameter("policyCode"), r.getParameter("q"),
                        page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                        page(r.getParameter("size"), "size", 20, 1, 100)));
    }

    @GetMapping("/ho-so/{application}")
    public Object application(@PathVariable String round, @PathVariable String application, HttpServletRequest r) {
        PublicationHttp.query(r);
        return read(r, () -> reads.application(id(round, "roundId"), id(application, "applicationId")));
    }

    @GetMapping("/lich-su")
    public Object history(@PathVariable String round, HttpServletRequest r) {
        PublicationHttp.query(r, "category", "page", "size");
        return read(r,
                () -> reads.history(id(round, "roundId"), Objects.toString(r.getParameter("category"), "all"),
                        page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                        page(r.getParameter("size"), "size", 20, 1, 100)));
    }

}
