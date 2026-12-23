package pbl6.ctsv.mghp.controller.signing;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.signing.SigningSupportService;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/nen-tang/quan-tri/ky-so/mghp")
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningSupportController {

    public final SigningSupportService support;

    public final SigningSupportHttp http;

    public SigningSupportController(SigningSupportService support, SigningSupportHttp http) {
        this.support = support;
        this.http = http;
    }

    public AuthAccess.Principal principal(HttpServletRequest r) {
        return http.principal(r);
    }

    public void query(HttpServletRequest r, String... allowed) {
        http.query(r, allowed);
    }

    public JsonNode body(HttpServletRequest r) throws IOException {
        return http.body(r);
    }

    public ResponseEntity<?> reply(ApplicationDetail view) {
        return http.reply(view);
    }

    public ResponseEntity<?> reply(Map<String, Object> view) {
        return http.reply(view);
    }

    @GetMapping("/su-co")
    public ResponseEntity<?> list(HttpServletRequest r) {
        query(r, "status", "q", "page", "size");
        return reply(support.list(principal(r), r.getParameter("status") == null ? "waiting" : r.getParameter("status"),
                r.getParameter("q") == null ? "" : r.getParameter("q"),
                page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                page(r.getParameter("size"), "size", 20, 1, 100)));
    }

    @GetMapping("/su-co/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        query(r);
        return reply(support.read(principal(r), id(id, "id")));
    }

    @PostMapping("/su-co/{id}/bat-dau")
    public ResponseEntity<?> start(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        return reply(support.change(principal(r), id(id, "id"), "start", body(r), r.getHeader("If-Match")));
    }

    @PostMapping("/su-co/{id}/ket-thuc")
    public ResponseEntity<?> finish(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        return reply(support.change(principal(r), id(id, "id"), "finish", body(r), r.getHeader("If-Match")));
    }

    @PostMapping("/su-co/{id}/ghi-chu")
    public ResponseEntity<?> note(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        return reply(support.note(principal(r), id(id, "id"), body(r), r.getHeader("If-Match")));
    }

    @GetMapping("/tep-luu-cho")
    public ResponseEntity<?> files(HttpServletRequest r) {
        query(r, "filter");
        return reply(support.files(principal(r), r.getParameter("filter") == null ? "all" : r.getParameter("filter")));
    }

    @PostMapping("/tep-luu-cho/{operation}/xoa")
    public ResponseEntity<?> delete(@PathVariable String operation, HttpServletRequest r) throws IOException {
        query(r);
        UUID id;
        try {
            id = UUID.fromString(operation);
            if (!id.toString().equals(operation))
                throw new IllegalArgumentException();
        }
        catch (IllegalArgumentException e) {
            throw IntakeProblem.invalid("operationId");
        }
        return reply(support.deleteFile(principal(r), id, body(r)));
    }

}
