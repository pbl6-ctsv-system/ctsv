package pbl6.ctsv.shcn.phancongtonghop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import pbl6.ctsv.shcn.phancongtonghop.service.*;
import pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningService;
import pbl6.ctsv.shcn.phancongtonghop.dto.BghSigningDtos.HoSoKyTongHopDTO;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import static pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Quyen.*;
import static pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.*;

@RestController
@RequestMapping("/api/shcn/phan-cong-tong-hop")
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhanCongTongHopController {
    private final AuthAccess auth;
    private final PhanCongTongHopService service;
    private final PhanCongTongHopApprovalService approval;
    private final PhanCongTongHopRequests requests;
    private final BghSigningService signing;

    public PhanCongTongHopController(AuthAccess auth, PhanCongTongHopService service,
            PhanCongTongHopApprovalService approval, BghSigningService signing,
            PhanCongTongHopRequests requests) {
        this.auth = auth;
        this.service = service;
        this.approval = approval;
        this.signing = signing;
        this.requests = requests;
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || headers.getFirst().length() == 7)
            throw new PhanCongTongHopFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private ResponseEntity<?> response(Object value) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(value);
    }

    private PageQuery page(HttpServletRequest r) {
        return PhanCongTongHopRequests.page(r.getParameter("page"), r.getParameter("size"),
                r.getParameter("q"));
    }

    private String optionalLabel(HttpServletRequest r, String field, int max) {
        return r.getParameter(field) == null ? null : label(r.getParameter(field), field, max);
    }

    @GetMapping("/nam-hoc")
    public ResponseEntity<?> namHoc(HttpServletRequest r) {
        return response(service.thucHien(principal(r), READ, a -> {
            requests.query(r);
            return service.namHoc();
        }));
    }

    @GetMapping("/tinh-hinh-khoa")
    public ResponseEntity<?> tinhHinh(HttpServletRequest r) {
        return response(service.thucHien(principal(r), READ, a -> {
            requests.query(r, "namHoc", "maHocKy");
            return service.tinhHinh(label(r.getParameter("namHoc"), "namHoc", 20),
                    optionalLabel(r, "maHocKy", 32));
        }));
    }

    @GetMapping
    public ResponseEntity<?> list(HttpServletRequest r) {
        return response(service.thucHien(principal(r), READ, a -> {
            requests.query(r, "namHoc", "trangThai", "page", "size");
            return service.danhSach(a, optionalLabel(r, "namHoc", 20), state(r.getParameter("trangThai")),
                    page(r));
        }));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable String id, HttpServletRequest r) {
        return response(service.thucHien(principal(r), READ, a -> {
            requests.query(r);
            return service.chiTiet(a, id(id, "id"));
        }));
    }

    @GetMapping("/{id}/chi-tiet-lop")
    public ResponseEntity<?> lines(@PathVariable String id, HttpServletRequest r) {
        return response(service.thucHien(principal(r), READ, a -> {
            requests.query(r, "maKhoa", "q", "page", "size");
            return service.chiTietLop(a, id(id, "id"), optionalLabel(r, "maKhoa", 32), page(r));
        }));
    }

    @PostMapping
    public ResponseEntity<?> create(HttpServletRequest r) {
        var result = service.thucHien(principal(r), PREPARE,
                a -> service.tao(a, requests.tao(requests.body(r))));
        return ResponseEntity.created(URI.create("/api/shcn/phan-cong-tong-hop/" + result.id()))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(result);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> save(@PathVariable String id, HttpServletRequest r) {
        return response(service.thucHien(principal(r), PREPARE,
                a -> service.luu(a, id(id, "id"), requests.luu(requests.body(r)))));
    }

    @PostMapping("/{id}/dong-bo-khoa")
    public ResponseEntity<?> sync(@PathVariable String id, HttpServletRequest r) {
        return response(service.thucHien(principal(r), PREPARE,
                a -> service.dongBo(a, id(id, "id"), requests.lenh(requests.body(r)))));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, HttpServletRequest r) {
        service.thucHien(principal(r), PREPARE, a -> {
            service.xoa(a, id(id, "id"), requests.lenh(requests.body(r)));
            return null;
        });
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "private, no-store").build();
    }

    @PostMapping("/{id}/trinh-pho-phong")
    public ResponseEntity<?> submit(@PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        return response(service.trinh(p, id(id, "id"), () -> requests.lenh(requests.body(r))));
    }

    @PostMapping("/{id}/xem-truoc-pdf")
    public ResponseEntity<?> preview(@PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        return response(service.xemTruoc(p, id(id, "id"), () -> requests.lenh(requests.body(r))));
    }

    @PostMapping("/{id}/xac-nhan")
    public ResponseEntity<?> confirm(@PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        return response(approval.xacNhan(p, id(id, "id"), () -> requests.xacNhan(requests.body(r))));
    }

    @PostMapping("/{id}/tra-lai")
    public ResponseEntity<?> reject(@PathVariable String id, HttpServletRequest r) {
        var p = principal(r);
        return response(approval.traLai(p, id(id, "id"), () -> requests.traLai(requests.body(r))));
    }

    private ResponseEntity<HoSoKyTongHopDTO> dossier(HoSoKyTongHopDTO value, HttpStatus status) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .eTag("\"" + value.version() + "\"").body(value);
    }

    @GetMapping("/{id}/ho-so-ky")
    public ResponseEntity<?> signingDossier(@PathVariable String id, HttpServletRequest r) {
        return dossier(signing.hoSo(principal(r), () -> {
            requests.query(r);
            return id(id, "id");
        }), HttpStatus.OK);
    }

    @PostMapping("/{id}/ky-so")
    public ResponseEntity<?> sign(@PathVariable String id, HttpServletRequest r) {
        return dossier(signing.kySo(principal(r), () -> id(id, "id"), () -> requests.kySo(requests.body(r))),
                HttpStatus.ACCEPTED);
    }

    @PostMapping("/{id}/ky-so/doi-soat")
    public ResponseEntity<?> reconcile(@PathVariable String id, HttpServletRequest r) {
        return dossier(
                signing.doiSoat(principal(r), () -> id(id, "id"), () -> requests.doiSoat(requests.body(r))),
                HttpStatus.ACCEPTED);
    }
}
