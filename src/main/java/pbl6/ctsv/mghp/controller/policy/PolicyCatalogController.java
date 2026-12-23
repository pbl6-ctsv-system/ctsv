package pbl6.ctsv.mghp.controller.policy;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.mghp.controller.intake.ConfigurationHttp;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogUseCases;
import pbl6.ctsv.mghp.validator.policy.PolicyRules;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/chinh-sach")
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class PolicyCatalogController {

    public final ConfigurationHttp http;

    public final PolicyCatalogUseCases service;

    public PolicyCatalogController(ConfigurationHttp http, PolicyCatalogUseCases service) {
        this.http = http;
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<?> create(HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "code,name");
        var result = service.createRoot(p, n);
        return http.response(result, 201, true,
                "/api/ctsv/mghp/quan-ly/chinh-sach/" + ((Map<?, ?>) result.body()).get("id"));
    }

    @GetMapping("/{policy}")
    public ResponseEntity<?> read(@PathVariable String policy, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(service.root(p, policy), 200, true, null);
    }

    @PutMapping("/{policy}")
    public ResponseEntity<?> update(@PathVariable String policy, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        var n = http.body(r, "code,name");
        return http.response(service.updateRoot(p, policy, n, http.condition(r)), 200, true, null);
    }

    @DeleteMapping("/{policy}")
    public ResponseEntity<?> delete(@PathVariable String policy, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        service.deleteRoot(p, policy, http.condition(r));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/{policy}/ngung-su-dung")
    public ResponseEntity<?> retire(@PathVariable String policy, HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(service.retireRoot(p, policy, http.condition(r)), 200, true, null);
    }

    @GetMapping("/{policy}/phien-ban/{version}")
    public ResponseEntity<?> version(@PathVariable String policy, @PathVariable String version, HttpServletRequest r)
            throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(service.version(p, policy, version), 200, true, null);
    }

    @PutMapping("/{policy}/phien-ban/{version}")
    public ResponseEntity<?> save(@PathVariable String policy, @PathVariable String version, HttpServletRequest r)
            throws Exception {
        var p = http.principal(r);
        var n = http.body(r, PolicyRules.FIELDS);
        return http.response(service.updateVersion(p, policy, version, n, http.condition(r)), 200, true, null);
    }

    @DeleteMapping("/{policy}/phien-ban/{version}")
    public ResponseEntity<?> deleteVersion(@PathVariable String policy, @PathVariable String version,
            HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        service.deleteVersion(p, policy, version, http.condition(r));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/{policy}/phien-ban/{version}/ngung-su-dung")
    public ResponseEntity<?> retireVersion(@PathVariable String policy, @PathVariable String version,
            HttpServletRequest r) throws Exception {
        var p = http.principal(r);
        http.query(r);
        return http.response(service.retireVersion(p, policy, version, http.condition(r)), 200, true, null);
    }

}
