package pbl6.ctsv.shcn.kiennghi.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;
import pbl6.ctsv.shcn.kiennghi.service.KienNghiService;
import pbl6.ctsv.shcn.kiennghi.validation.KienNghiRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class KienNghiController {
    private final AuthAccess auth;
    private final KienNghiService service;
    private final KienNghiRequests requests;

    public KienNghiController(AuthAccess auth, KienNghiService service, KienNghiRequests requests) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new KienNghiFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> ok(Object body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(body);
    }

    @GetMapping("/api/shcn/tra-cuu/dot-da-phat-hanh")
    public ResponseEntity<?> publishedRounds(HttpServletRequest r) {
        return ok(service.publishedRounds(principal(r), () -> requests.get(r)));
    }

    @GetMapping("/api/shcn/tra-cuu/don-vi-xu-ly")
    public ResponseEntity<?> units(HttpServletRequest r) {
        return ok(service.units(principal(r), () -> requests.get(r)));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/tiep-nhan-bao-cao-khoa")
    public ResponseEntity<?> progress(@PathVariable String dotId, HttpServletRequest r) {
        return ok(service.progress(principal(r), () -> requests.id(dotId), () -> requests.get(r)));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi")
    public ResponseEntity<?> list(@PathVariable String dotId, HttpServletRequest r) {
        return ok(service.list(principal(r), () -> requests.id(dotId), () -> requests.list(r)));
    }

    @PutMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi/gan-don-vi")
    public ResponseEntity<?> assign(@PathVariable String dotId, HttpServletRequest r) {
        return ok(service.assign(principal(r), () -> requests.id(dotId), () -> requests.assign(r)));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi/gop")
    public ResponseEntity<?> merge(@PathVariable String dotId, HttpServletRequest r) {
        var saved = service.merge(principal(r), () -> requests.id(dotId), () -> requests.merge(r));
        return ResponseEntity
                .created(URI.create("/api/shcn/dot-sinh-hoat/" + saved.dotId() + "/kien-nghi/" + saved.id()))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(saved);
    }

    @PatchMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi/{tongHopId}")
    public ResponseEntity<?> edit(@PathVariable String dotId, @PathVariable String tongHopId,
            HttpServletRequest r) {
        return ok(service.edit(principal(r), () -> requests.id(dotId), () -> requests.id(tongHopId),
                () -> requests.edit(r)));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi/{tongHopId}/tach-gop")
    public ResponseEntity<?> split(@PathVariable String dotId, @PathVariable String tongHopId,
            HttpServletRequest r) {
        return ok(service.split(principal(r), () -> requests.id(dotId), () -> requests.id(tongHopId),
                () -> requests.split(r)));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/kien-nghi/xuat-excel")
    public ResponseEntity<byte[]> export(@PathVariable String dotId, HttpServletRequest r) {
        byte[] file = service.export(principal(r), () -> requests.id(dotId), () -> requests.export(r));
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("kien-nghi-dot-" + dotId + ".xlsx").build()
                                .toString())
                .contentType(MediaType
                        .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file);
    }
}
