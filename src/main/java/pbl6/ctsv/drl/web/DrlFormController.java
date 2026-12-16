package pbl6.ctsv.drl.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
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
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.web.DrlProblemAdvice.invalidField;

@RestController
@RequestMapping(DrlFormController.PATH)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlFormController {
    static final String PATH = "/api/ctsv/drl/quan-ly/bieu-mau";
    private static final int MAX_BYTES = 1_048_576;
    private static final List<String> ADJUST = List.of("adjust");
    private static final List<String> CREATE = List.of("create");

    record Paging(int number, int size, long totalElements, long totalPages) {}
    record Meta(String moduleCode, String scope) {}
    record Item(@JsonUnwrapped DrlFormReader.Item form, List<String> allowedActions) {}
    record Detail(@JsonUnwrapped DrlFormReader.Detail form, List<String> allowedActions) {}
    record Collection(List<Item> items, Paging page, List<String> allowedActions, Meta meta) {}

    private final DrlFormService service;

    public DrlFormController(DrlFormService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Collection> list(HttpServletRequest request) {
        long actor = actor(request);
        requireQuery(request, Set.of("page", "size", "formCode"));
        int page = number(request, "page", 0, 0, Integer.MAX_VALUE);
        int size = number(request, "size", 20, 1, 100);
        String code = request.getParameter("formCode");
        if (code != null) {
            code = DrlFormPayload.trimCode(code);
            if (code.isEmpty() || code.length() > 64) {
                throw invalidField("formCode", "Mã biểu mẫu phải có từ 1 đến 64 đơn vị UTF-16.");
            }
        }
        var result = service.list(actor, page, size, code);
        var items = result.items().stream().map(row -> new Item(row, ADJUST)).toList();
        var paging = new Paging(page, size, result.totalElements(), Math.ceilDiv(result.totalElements(), size));
        return headers(ResponseEntity.ok()).body(new Collection(items, paging, CREATE, new Meta("DRL", "QUAN_LY")));
    }

    @GetMapping("/{formVersionId}")
    ResponseEntity<Detail> detail(HttpServletRequest request, @PathVariable String formVersionId) {
        long actor = actor(request);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(new Detail(service.detail(actor, id(formVersionId)), ADJUST));
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DrlFormService.Receipt> create(HttpServletRequest request) throws IOException {
        return write(request, actor(request), null);
    }

    @PostMapping(value = "/{formVersionId}/phien-ban", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DrlFormService.Receipt> derive(HttpServletRequest request, @PathVariable String formVersionId)
            throws IOException {
        return write(request, actor(request), id(formVersionId));
    }

    private ResponseEntity<DrlFormService.Receipt> write(HttpServletRequest request, long actor, Long baseId)
            throws IOException {
        requireJson(request);
        requireQuery(request, Set.of());
        var key = DrlRequestHeaders.requireIdempotencyKey(request);
        if (request.getContentLengthLong() > MAX_BYTES) {
            throw DrlProblemAdvice.payloadTooLarge();
        }
        byte[] input = request.getInputStream().readNBytes(MAX_BYTES + 1);
        var result = service.save(actor, baseId, key, input);
        var location = URI.create(PATH + "/" + result.receipt().formVersionId());
        return headers(ResponseEntity.created(location))
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.receipt());
    }

    private static ResponseEntity.BodyBuilder headers(ResponseEntity.BodyBuilder response) {
        return response.header(HttpHeaders.CACHE_CONTROL, "no-store, private").varyBy(HttpHeaders.AUTHORIZATION);
    }

    private static long actor(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request)
                .orElseThrow(() -> DrlProblemAdvice.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)))
                .userId();
    }

    private static void requireJson(HttpServletRequest request) {
        try {
            var type = MediaType.parseMediaType(request.getContentType());
            if (!"application".equals(type.getType()) || !"json".equals(type.getSubtype())
                    || (type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset()))) {
                throw DrlProblemAdvice.unsupportedMediaType();
            }
        } catch (IllegalArgumentException invalid) {
            throw DrlProblemAdvice.unsupportedMediaType();
        }
    }

    private static void requireQuery(HttpServletRequest request, Set<String> allowed) {
        request.getParameterMap().forEach((name, values) -> {
            if (!allowed.contains(name) || values.length != 1) {
                throw invalidField("query", "Tham số truy vấn không hợp lệ hoặc bị lặp.");
            }
        });
    }

    private static long id(String value) {
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException overflow) {
                throw invalidField("formVersionId", "ID phiên bản vượt miền cho phép.");
            }
        }
        throw invalidField("formVersionId", "ID phiên bản phải là số nguyên dương.");
    }

    private static int number(HttpServletRequest request, String name, int fallback, int min, int max) {
        String value = request.getParameter(name);
        if (value == null) {
            return fallback;
        }
        if (value.matches("[0-9]{1,10}")) {
            long number = Long.parseLong(value);
            if (number >= min && number <= max) {
                return (int) number;
            }
        }
        throw invalidField(name, "Tham số phân trang không hợp lệ.");
    }
}
