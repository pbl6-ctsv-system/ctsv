package pbl6.ctsv.mghp.controller.intake;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.service.intake.MghpFileUseCases;
import pbl6.ctsv.mghp.service.intake.MghpFiles;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;
import pbl6.ctsv.shared.files.ManagedFiles;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/tep")
@ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
public class MghpFileController {

    public final AuthAccess auth;

    public final ManagedFiles files;

    private final MghpFileUseCases useCases;

    public MghpFileController(AuthAccess auth, ManagedFiles files, MghpFileUseCases useCases) {
        this.auth = auth;

        this.files = files;
        this.useCases = useCases;

    }

    public AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new AuthorizationFailure(401, "UNAUTHENTICATED", "RELOGIN");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    @PostMapping("/minh-chung")
    public ResponseEntity<?> evidence(HttpServletRequest r) throws IOException {
        return upload(r, true);
    }

    @PostMapping("/van-ban")
    public ResponseEntity<?> document(HttpServletRequest r) throws IOException {
        return upload(r, false);
    }

    public ResponseEntity<?> upload(HttpServletRequest r, boolean evidence) throws IOException {
        var p = principal(r);
        var actor = useCases.authorizeUpload(p, evidence,
                evidence ? FoundationAuthzRequestContext.requireIdentity(r) : null);
        if (r.getQueryString() != null)
            throw IntakeProblem.invalid("query");
        var ids = Collections.list(r.getHeaders("Idempotency-Key"));
        if (ids.size() != 1)
            throw IntakeProblem.invalid("Idempotency-Key");
        UUID operation = uuid(ids.getFirst());
        // The shared parser owns the stream, ledger and spool. No SQL transaction across
        // storage calls.
        var result = evidence ? files.uploadEvidence(MghpFiles.SCOPE, operation, actor.userId(), r)
                : files.upload(MghpFiles.SCOPE, operation, actor.userId(), r);
        useCases.upload(p, actor, evidence, evidence ? FoundationAuthzRequestContext.requireIdentity(r) : null);
        return ResponseEntity.status(result.replay() ? 200 : 201)
            .cacheControl(CacheControl.noStore())
            .header("Idempotency-Replayed", String.valueOf(result.replay()))
            .location(URI.create("/api/ctsv/mghp/" + (evidence ? "ca-nhan" : "quan-ly") + "/tep/" + result.file().id()
                    + "/noi-dung"))
            .body(dto(result.file()));
    }

    @GetMapping("/luot-tai/{operation}")
    public ResponseEntity<?> operation(@PathVariable String operation, HttpServletRequest r) {
        var p = principal(r);
        var a = useCases.identify(p);
        get(r);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.operation(operation, a));
    }

    @GetMapping("/{idTep}/noi-dung")
    public ResponseEntity<?> download(@PathVariable String idTep, HttpServletRequest r) {
        var p = principal(r);
        var a = useCases.identify(p);
        get(r);
        long id = IntakeRules.id(idTep, "idTep");
        var pdf = useCases.readDocument(p, a, id);
        byte[] bytes = pdf.bytes();
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PDF)
            .contentLength(bytes.length)
            .header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(pdf.name(), StandardCharsets.UTF_8).build().toString())
            .body(bytes);
    }

    public static UUID uuid(String value) {
        if (value == null
                || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw IntakeProblem.invalid("Idempotency-Key");
        return UUID.fromString(value);
    }

    public static void get(HttpServletRequest r) {
        if (r.getQueryString() != null || r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null)
            throw IntakeProblem.invalid("request");
    }

    public static Map<String, Object> dto(ManagedFiles.Info f) {
        return IntakeMapping.map("id", f.id(), "fileName", f.name(), "contentType", "application/pdf", "size",
                Long.toString(f.size()), "sha256", f.sha256(), "state", f.ready() ? "ready" : "pending");
    }

    public static AuthorizationFailure missing() {
        return new AuthorizationFailure(404, "RESOURCE_NOT_FOUND", "NONE");
    }

}
