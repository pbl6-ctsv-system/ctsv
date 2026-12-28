package pbl6.ctsv.shcn.thongbaodot.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import java.util.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService;
import pbl6.ctsv.shcn.thongbaodot.validation.ThongBaoDotRequests;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;
import pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningService;
import pbl6.ctsv.shcn.thongbaodot.validation.PhoPhongSigningRequests;

@RestController
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class ThongBaoDotController {
    private final AuthAccess auth;
    private final ThongBaoDotService service;
    private final DotRequests requests;
    private final ThongBaoDotRequests validator = new ThongBaoDotRequests();
    private final PhoPhongSigningService signing;
    private final PhoPhongSigningRequests signingRequests = new PhoPhongSigningRequests();

    public ThongBaoDotController(AuthAccess auth, ThongBaoDotService service, DotRequests requests) {
        this(auth, service, requests, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ThongBaoDotController(AuthAccess auth, ThongBaoDotService service, DotRequests requests,
            PhoPhongSigningService signing) {
        this.auth = auth;
        this.service = service;
        this.requests = requests;
        this.signing = signing;
    }

    private AuthAccess.Principal principal(HttpServletRequest request) {
        var h = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer ") || h.getFirst().length() == 7)
            throw new ThongBaoDotFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    private ResponseEntity<?> response(int status, Object dto) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(dto);
    }

    private long id(AuthAccess.Principal principal, ThongBaoDotService.Action action, String value) {
        return service.execute(principal, action, a -> DotRequests.id(value));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao")
    public ResponseEntity<?> list(@PathVariable String dotId, HttpServletRequest r) {
        var p = principal(r);
        service.execute(p, ThongBaoDotService.Action.READ, a -> {
            requests.get(r);
            return null;
        });
        return response(200, service.list(p, DotRequests.id(dotId)));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao")
    public ResponseEntity<?> upload(@PathVariable String dotId, HttpServletRequest r) {
        var p = principal(r);
        long dot = id(p, ThongBaoDotService.Action.PREPARE, dotId);
        return response(201, service.upload(p, dot, () -> {
            if (r.getQueryString() != null || !(r instanceof MultipartHttpServletRequest m)
                    || !r.getParameterMap().isEmpty() || m.getMultiFileMap().size() != 1
                    || !m.getMultiFileMap().containsKey("file") || m.getFiles("file").size() != 1)
                throw new ThongBaoDotFailure(400, "VALIDATION_ERROR");
            var file = m.getFile("file");
            if (file == null || !"application/pdf".equalsIgnoreCase(file.getContentType()))
                throw new ThongBaoDotFailure(400, "PDF_INVALID");
            if (file.getSize() > CaPdfPreflight.MAX_BYTES)
                throw new ThongBaoDotFailure(413, "SHCN_PDF_VUOT_DUNG_LUONG");
            try (var in = file.getInputStream()) {
                var bytes = in.readNBytes(CaPdfPreflight.MAX_BYTES + 1);
                if (bytes.length > CaPdfPreflight.MAX_BYTES)
                    throw new ThongBaoDotFailure(413, "SHCN_PDF_VUOT_DUNG_LUONG");
                return bytes;
            } catch (java.io.IOException e) {
                throw new ThongBaoDotFailure(400, "PDF_INVALID");
            }
        }));
    }

    @DeleteMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}")
    public ResponseEntity<?> delete(@PathVariable String dotId, @PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        long dot = id(p, ThongBaoDotService.Action.PREPARE, dotId);
        service.delete(p, dot, DotRequests.id(id), () -> requests.ifMatch(r));
        return response(204, null);
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/trinh-pho-phong")
    public ResponseEntity<?> submit(@PathVariable String dotId, @PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        long dot = id(p, ThongBaoDotService.Action.SUBMIT, dotId);
        return response(200,
                service.submit(p, dot, DotRequests.id(id), () -> validator.submit(requests.body(r))));
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/lich-hop/xuat-excel")
    public ResponseEntity<?> export(@PathVariable String dotId, HttpServletRequest r) {
        var p = principal(r);
        long id = id(p, ThongBaoDotService.Action.EXPORT, dotId);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("lich-hop-shcn-dot-" + id + ".xlsx").build()
                                .toString())
                .contentType(MediaType
                        .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(service.export(p, id, () -> requests.get(r)));
    }

    private long[] signingIds(AuthAccess.Principal p, boolean write, String dot, String id) {
        return signing.execute(p, write, a -> new long[] { DotRequests.id(dot), DotRequests.id(id) });
    }

    @GetMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/ho-so-ky")
    public ResponseEntity<?> dossier(@PathVariable String dotId, @PathVariable String id,
            HttpServletRequest r) {
        var p = principal(r);
        var ids = signingIds(p, false, dotId, id);
        signing.execute(p, false, a -> {
            requests.get(r);
            return null;
        });
        return response(200, signing.hoSo(p, ids[0], ids[1]));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/duyet-ky")
    public ResponseEntity<?> sign(@PathVariable String dotId, @PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        var ids = signingIds(p, true, dotId, id);
        return response(202, signing.duyetKy(p, ids[0], ids[1], () -> signingRequests.sign(requests.body(r))));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/tra-lai")
    public ResponseEntity<?> returnNotice(@PathVariable String dotId, @PathVariable String id,
            HttpServletRequest r) {
        var p = principal(r);
        var ids = signingIds(p, true, dotId, id);
        return response(200, signing.traLai(p, ids[0], ids[1], () -> signingRequests.reason(requests.body(r))));
    }

    @PostMapping("/api/shcn/dot-sinh-hoat/{dotId}/thong-bao/{id}/doi-soat-ky")
    public ResponseEntity<?> reconcile(@PathVariable String dotId, @PathVariable String id,
            HttpServletRequest r) {
        var p = principal(r);
        var ids = signingIds(p, true, dotId, id);
        return response(202,
                signing.doiSoat(p, ids[0], ids[1], () -> signingRequests.reason(requests.body(r))));
    }
}
