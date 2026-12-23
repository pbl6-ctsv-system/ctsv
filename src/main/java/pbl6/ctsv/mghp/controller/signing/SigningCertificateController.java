package pbl6.ctsv.mghp.controller.signing;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.mghp.service.signing.SigningCertificateService;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/nen-tang/quan-tri/ky-so/mghp")
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningCertificateController {

    public final SigningSupportHttp http;

    public final SigningCertificateService certificates;

    public SigningCertificateController(SigningSupportHttp http, SigningCertificateService certificates) {
        this.http = http;
        this.certificates = certificates;
    }

    @GetMapping("/chung-thu")
    public ResponseEntity<?> list(HttpServletRequest r) {
        http.query(r, "filter");
        return http.reply(certificates.list(http.principal(r),
                r.getParameter("filter") == null ? "all" : r.getParameter("filter")));
    }

    @GetMapping("/chung-thu/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        http.query(r);
        return http.reply(certificates.read(http.principal(r), id(id, "id")));
    }

    @PostMapping("/chung-thu/kiem-tra")
    public ResponseEntity<?> all(HttpServletRequest r) throws IOException {
        http.query(r);
        var p = http.principal(r);
        shape(http.body(r), List.of());
        return http.reply(certificates.checkAll(p));
    }

    @PostMapping("/chung-thu/{id}/kiem-tra")
    public ResponseEntity<?> check(@PathVariable String id, HttpServletRequest r) throws IOException {
        http.query(r);
        var p = http.principal(r);
        shape(http.body(r), List.of());
        return http.reply(certificates.check(p, id(id, "id")));
    }

    @PostMapping("/chung-thu/{id}/ghi-chu")
    public ResponseEntity<?> note(@PathVariable String id, HttpServletRequest r) throws IOException {
        http.query(r);
        return http.reply(certificates.note(http.principal(r), id(id, "id"), http.body(r), r.getHeader("If-Match")));
    }

    @PostMapping("/chung-thu/{id}/gia-han")
    public ResponseEntity<?> renew(@PathVariable String id, HttpServletRequest r) throws IOException {
        http.query(r);
        var result = certificates.renew(http.principal(r), id(id, "id"), http.body(r), r.getHeader("If-Match"));
        return ResponseEntity.status(result.created() ? 201 : 200)
            .cacheControl(CacheControl.noStore())
            .eTag(result.detail().tag())
            .body(result.detail().body());
    }

    @PostMapping("/chung-thu/{id}/kiem-tra-gia-han")
    public ResponseEntity<?> renewal(@PathVariable String id, HttpServletRequest r) throws IOException {
        http.query(r);
        var p = http.principal(r);
        shape(http.body(r), List.of());
        return http.reply(certificates.checkRenewal(p, id(id, "id")));
    }

}
