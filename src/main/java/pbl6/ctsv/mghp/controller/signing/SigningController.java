package pbl6.ctsv.mghp.controller.signing;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.service.signing.SigningService;
import pbl6.ctsv.mghp.service.signing.SigningUseCases;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.id;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningController {

    public final AuthAccess auth;

    public final SigningService signing;

    private final SigningUseCases useCases;

    public final ObjectMapper json;

    public SigningController(AuthAccess auth, SigningService signing, SigningUseCases useCases, ObjectMapper json) {
        this.auth = auth;

        this.signing = signing;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    public void query(HttpServletRequest r, String... allowed) {
        for (var e : r.getParameterMap().entrySet())
            if (!List.of(allowed).contains(e.getKey()) || e.getValue().length != 1)
                throw IntakeProblem.invalid("query");
        if ("GET".equals(r.getMethod()) && (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null))
            throw IntakeProblem.invalid("body");
    }

    public JsonNode body(HttpServletRequest r) throws IOException {
        try {
            if (r.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(r.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        if (r.getHeader("Content-Encoding") != null && !"identity".equalsIgnoreCase(r.getHeader("Content-Encoding")))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        var bytes = r.getInputStream().readNBytes(1048577);
        if (bytes.length > 1048576)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw IntakeProblem.invalid("body");
        }
    }

    public ResponseEntity<?> reply(ApplicationDetail view, int status) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(view.tag());
        if (status == 201 && view.body().containsKey("documentId"))
            response.location(URI.create("/api/ctsv/mghp/quan-ly/phien-ban-van-ban/" + view.body().get("id")));
        if (status == 201 && view.body().containsKey("documentVersionId"))
            response.location(URI.create("/api/ctsv/mghp/quan-ly/yeu-cau-ky/" + view.body().get("id")));
        return response.body(view.body());
    }

    @PostMapping("/bien-ban/{id}/van-ban")
    public ResponseEntity<?> minutes(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        return reply(useCases.minutes(p, id, b, r.getHeader("If-Match")), 201);
    }

    @PostMapping("/phien-ban-quyet-dinh/{id}/van-ban")
    public ResponseEntity<?> decision(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        return reply(useCases.decision(p, id, b, r.getHeader("If-Match")), 201);
    }

    @GetMapping("/phien-ban-van-ban/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        query(r);
        var p = principal(r);
        return reply(useCases.read(p, id), 200);
    }

    @PostMapping("/phien-ban-van-ban/{id}/yeu-cau-ky")
    public ResponseEntity<?> prepare(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        var result = useCases.prepare(p, id, b);
        return reply(result.detail(), result.created() ? 201 : 200);
    }

    @GetMapping("/yeu-cau-ky/{id}")
    public ResponseEntity<?> request(@PathVariable String id, HttpServletRequest r) {
        query(r);
        var p = principal(r);
        return reply(useCases.request(p, id), 200);
    }

    @PostMapping("/yeu-cau-ky/{id}/gui-ky")
    public ResponseEntity<?> sign(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        return reply(signing.enqueue(principal(r), id(id, "id"), body(r), r.getHeader("If-Match")), 202);
    }

    @PostMapping("/yeu-cau-ky/{id}/doi-soat")
    public ResponseEntity<?> reconcile(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        return reply(useCases.reconcile(p, id, b, r.getHeader("If-Match")), 202);
    }

    @GetMapping("/tai-lieu-ky")
    public ResponseEntity<?> list(HttpServletRequest r) {
        query(r, "status", "mine", "page", "size", "view", "academicYear", "semesterId", "roundId");
        var p = principal(r);
        String mine = r.getParameter("mine");
        if (mine != null && !Set.of("true", "false").contains(mine))
            throw IntakeProblem.invalid("mine");
        String view = r.getParameter("view") == null ? "all" : r.getParameter("view");
        if (!Set.of("all", "waiting", "handled").contains(view))
            throw IntakeProblem.invalid("view");
        int page = IntakeRules.page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                size = IntakeRules.page(r.getParameter("size"), "size", 20, 1, 100);
        String year;
        try {
            year = RoundSearch.year(r.getParameter("academicYear"));
        }
        catch (IllegalArgumentException e) {
            throw IntakeProblem.invalid("academicYear");
        }
        var filter = new RoundSearch(year,
                r.getParameter("semesterId") == null ? null : id(r.getParameter("semesterId"), "semesterId"),
                r.getParameter("roundId") == null ? null : id(r.getParameter("roundId"), "roundId"));
        return reply(useCases.list(p, r.getParameter("status"), mine, page, size, view, filter), 200);
    }

    @GetMapping("/buoc-ky/{id}/can-cu-gui-ky")
    public ResponseEntity<?> authorities(@PathVariable String id, HttpServletRequest r) {
        query(r);
        var p = principal(r);
        return reply(useCases.authorities(p, id), 200);
    }

    @PostMapping("/buoc-ky/{id}/can-cu-gui-ky")
    public ResponseEntity<?> authority(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        return reply(useCases.authority(p, id, b, r.getHeader("If-Match")), 201);
    }

    @PostMapping("/can-cu-gui-ky/{id}/thu-hoi")
    public ResponseEntity<?> revoke(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var p = principal(r);
        var b = body(r);
        return reply(useCases.revoke(p, id, b, r.getHeader("If-Match")), 200);
    }

}
