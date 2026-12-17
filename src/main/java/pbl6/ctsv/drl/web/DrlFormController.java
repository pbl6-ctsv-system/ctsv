package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.form.DrlFormPayload;
import pbl6.ctsv.drl.form.DrlFormReader;
import pbl6.ctsv.drl.form.DrlFormService;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlPaging;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;
import static pbl6.ctsv.drl.web.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.web.DrlWebRequests.actor;
import static pbl6.ctsv.drl.web.DrlWebRequests.headers;
import static pbl6.ctsv.drl.web.DrlWebRequests.page;
import static pbl6.ctsv.drl.web.DrlWebRequests.requireJson;
import static pbl6.ctsv.drl.web.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.web.DrlWebRequests.size;

@RestController
@RequestMapping(DrlFormController.PATH)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlFormController {
    static final String PATH = "/api/ctsv/drl/quan-ly/bieu-mau";
    private static final int MAX_BYTES = 1_048_576;
    private static final List<String> ADJUST = List.of("adjust");
    private static final List<String> CREATE = List.of("create");

    record Meta(String moduleCode, String scope) {}
    record Item(@JsonUnwrapped DrlFormReader.Item form, List<String> allowedActions) {}
    record Detail(@JsonUnwrapped DrlFormReader.Detail form, List<String> allowedActions) {}
    record Collection(List<Item> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    private final DrlFormService service;
    private final FoundationAuthzPort authz;

    public DrlFormController(DrlFormService service, FoundationAuthzPort authz) {
        this.service = service;
        this.authz = authz;
    }

    @GetMapping
    ResponseEntity<Collection> list(HttpServletRequest request) {
        long actor = manager(request);
        requireQuery(request, Set.of("page", "size", "formCode"));
        int pageNumber = page(request);
        int pageSize = size(request);
        String code = request.getParameter("formCode");
        if (code != null) {
            code = DrlFormPayload.trimCode(code);
            if (code.isEmpty() || code.length() > 64) {
                throw invalidField("formCode", "Mã biểu mẫu phải có từ 1 đến 64 ký tự.");
            }
        }
        var result = service.list(actor, pageNumber, pageSize, code);
        var items = result.items().stream().map(row -> new Item(row, ADJUST)).toList();
        var paging = DrlPaging.of(pageNumber, pageSize, result.totalElements());
        return headers(ResponseEntity.ok()).body(new Collection(items, paging, CREATE, new Meta("DRL", "QUAN_LY")));
    }

    @GetMapping("/{formVersionId}")
    ResponseEntity<Detail> detail(HttpServletRequest request, @PathVariable String formVersionId) {
        long actor = manager(request);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok())
                .body(new Detail(service.detail(actor, id(formVersionId, "formVersionId")), ADJUST));
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DrlFormService.Receipt> create(HttpServletRequest request) throws IOException {
        return write(request, manager(request), null);
    }

    @PostMapping(value = "/{formVersionId}/phien-ban", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DrlFormService.Receipt> derive(HttpServletRequest request, @PathVariable String formVersionId)
            throws IOException {
        long actor = manager(request);
        return write(request, actor, id(formVersionId, "formVersionId"));
    }

    private ResponseEntity<DrlFormService.Receipt> write(HttpServletRequest request, long actor, Long baseId)
            throws IOException {
        requireJson(request);
        requireQuery(request, Set.of());
        var key = DrlRequestHeaders.requireIdempotencyKey(request);
        if (request.getContentLengthLong() > MAX_BYTES) {
            throw DrlProblem.payloadTooLarge();
        }
        byte[] input = request.getInputStream().readNBytes(MAX_BYTES + 1);
        var result = service.save(actor, baseId, key, input);
        var location = URI.create(PATH + "/" + result.receipt().formVersionId());
        return headers(ResponseEntity.created(location))
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.receipt());
    }

    private long manager(HttpServletRequest request) {
        long actorId = actor(request);
        DrlAccess.requireManage(authz, actorId);
        return actorId;
    }
}
