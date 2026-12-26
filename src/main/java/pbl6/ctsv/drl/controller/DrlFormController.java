package pbl6.ctsv.drl.controller;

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
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Collection;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.FormDetail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.ListItem;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Meta;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Receipt;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.form.DrlFormService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.page;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireJson;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireManager;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.controller.DrlWebRequests.size;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;

@RestController
@RequestMapping(value = DrlFormController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlFormController {
    static final String PATH = "/api/ctsv/drl/quan-ly/bieu-mau";
    private static final int MAX_BYTES = 1_048_576;
    private static final List<String> ADJUST = List.of("adjust");
    private static final List<String> CREATE = List.of("create");

    private final DrlFormService service;
    private final FoundationAuthzPort authz;

    public DrlFormController(DrlFormService service, FoundationAuthzPort authz) {
        this.service = service;
        this.authz = authz;
    }

    @GetMapping
    ResponseEntity<Collection> list(HttpServletRequest request) {
        long actor = requireManager(request, authz);
        requireQuery(request, Set.of("page", "size", "formCode", "keyword"));
        int pageNumber = page(request);
        int pageSize = size(request);
        String code = request.getParameter("formCode");
        if (code != null) {
            code = DrlWire.trimText(code);
            if (code.isEmpty() || code.length() > 64) {
                throw invalidField("formCode", "Mã biểu mẫu phải có từ 1 đến 64 ký tự.");
            }
        }
        String keyword = request.getParameter("keyword");
        if (keyword != null) {
            keyword = DrlWire.trimText(keyword);
            if (keyword.isEmpty() || keyword.length() > 200) {
                throw invalidField("keyword", "Từ khóa phải có từ 1 đến 200 ký tự.");
            }
        }
        var result = service.list(actor, pageNumber, pageSize, code, keyword);
        var items = result.items().stream().map(row -> new ListItem(row, ADJUST)).toList();
        var paging = DrlPaging.of(pageNumber, pageSize, result.totalElements());
        return headers(ResponseEntity.ok()).body(new Collection(items, paging, CREATE, new Meta("DRL", "QUAN_LY")));
    }

    @GetMapping("/{formVersionId}")
    ResponseEntity<FormDetail> detail(HttpServletRequest request, @PathVariable String formVersionId) {
        long actor = requireManager(request, authz);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok())
                .body(new FormDetail(service.detail(actor, id(formVersionId, "formVersionId")), ADJUST));
    }

    @PostMapping
    ResponseEntity<Receipt> create(HttpServletRequest request) throws IOException {
        return write(request, requireManager(request, authz), null);
    }

    @PostMapping("/{formVersionId}/phien-ban")
    ResponseEntity<Receipt> derive(HttpServletRequest request, @PathVariable String formVersionId)
            throws IOException {
        long actor = requireManager(request, authz);
        return write(request, actor, id(formVersionId, "formVersionId"));
    }

    private ResponseEntity<Receipt> write(HttpServletRequest request, long actor, Long baseId)
            throws IOException {
        requireJson(request);
        requireQuery(request, Set.of());
        var key = DrlRequestHeaders.requireIdempotencyKey(request);
        if (request.getContentLengthLong() > MAX_BYTES) {
            throw DrlProblem.payloadTooLarge("Biểu mẫu không được vượt quá 1 MiB.");
        }
        byte[] input = request.getInputStream().readNBytes(MAX_BYTES + 1);
        var result = service.save(actor, baseId, key, input);
        var location = URI.create(PATH + "/" + result.receipt().formVersionId());
        return headers(ResponseEntity.created(location))
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.receipt());
    }
}
