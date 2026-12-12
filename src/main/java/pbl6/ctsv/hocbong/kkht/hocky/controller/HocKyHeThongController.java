package pbl6.ctsv.hocbong.kkht.hocky.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@RequestMapping({"/api/ctsv/hoc-bong/hoc-ky","/api/ctsv/hoc-bong/quan-ly/hoc-ky"})
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class HocKyHeThongController {
    private final AuthAccess auth;
    private final HocBongAccess access;
    private final HocKyHeThongService service;
    public HocKyHeThongController(AuthAccess auth, HocBongAccess access, HocKyHeThongService service) {
        this.auth = auth;
        this.access = access;
        this.service = service;
    }
    @GetMapping
    public ResponseEntity<HocKyHeThongDtos.Page> danhSach(HttpServletRequest request) {
        var result = access.executeConsistentRead(HocBongHttp.caller(request,auth), actor -> {
            var query = HocBongHttp.getQuery(request, "q", "page", "size");
            return service.danhSach(HocBongRequestValidator.queryText(HocBongHttp.parameter(query, "q")),
                    HocBongRequestValidator.page(HocBongHttp.parameter(query, "page"), HocBongHttp.parameter(query, "size")));
        });
        return response(result);
    }
    @GetMapping("/mac-dinh")
    public ResponseEntity<HocKyHeThongDtos.MacDinh> macDinh(HttpServletRequest request) {
        var result = access.executeConsistentRead(HocBongHttp.caller(request,auth), actor -> {
            HocBongHttp.getQuery(request);
            return service.macDinh();
        });
        return response(result);
    }
    @GetMapping("/{idHocKy}")
    public ResponseEntity<HocKyHeThongDtos.HocKy> doc(@PathVariable String idHocKy, HttpServletRequest request) {
        var result = access.executeConsistentRead(HocBongHttp.caller(request,auth), actor -> {
            HocBongHttp.getQuery(request);
            return service.doc(HocBongRequestValidator.id("idHocKy", idHocKy));
        });
        return response(result);
    }
    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
