package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import pbl6.ctsv.drl.dto.adjustment.DrlAdjustmentResponse.*;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse.ClassItem;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Command;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.PdfInput;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Target;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.*;
import static pbl6.ctsv.drl.controller.DrlRequestHeaders.requireIdempotencyKey;
import static pbl6.ctsv.drl.controller.DrlWebRequests.*;

@RestController
@RequestMapping(value = "/api/ctsv/drl/quan-ly/dot/{roundId}", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlAdjustmentController {
    private static final String ROOT = "/lop/{classRoundId}";
    private static final String BALLOT = ROOT + "/phieu/{ballotId}";
    private static final Set<String> PAGING = Set.of("page", "size");
    private static final int MAX_PDF = 10_000_000;
    private final DrlAdjustmentService service;

    public DrlAdjustmentController(DrlAdjustmentService service) {
        this.service = service;
    }

    private long require(HttpServletRequest request, boolean adjustOnly, Set<String> query) {
        long actor = actor(request);
        service.requirePermission(actor, adjustOnly);
        requireQuery(request, query);
        return actor;
    }

    private static Target target(String round, String root, String ballot) {
        return new Target(id(round, "roundId"), id(root, "classRoundId"), id(ballot, "ballotId"));
    }

    @GetMapping("/phieu-dieu-chinh")
    ResponseEntity<Lookup> lookup(HttpServletRequest request, @PathVariable String roundId) {
        long actor = actor(request);
        service.requireLookupPermission(actor);
        requireQuery(request, Set.of("page", "size", "keyword", "facultyRoundId", "classRoundId", "adjusted"));
        String adjusted = request.getParameter("adjusted");
        if (adjusted != null && !"true".equals(adjusted) && !"false".equals(adjusted)) {
            throw DrlProblem.invalidField("adjusted", "Giá trị phải là true hoặc false.");
        }
        var filter = new DrlAdjustmentService.Filter(keyword(request.getParameter("keyword")),
                optionalScope(request, "facultyRoundId"), optionalScope(request, "classRoundId"),
                adjusted == null ? null : Boolean.valueOf(adjusted));
        return headers(ResponseEntity.ok()).body(service.lookup(actor, id(roundId, "roundId"), filter,
                page(request), size(request)));
    }

    private static Long optionalScope(HttpServletRequest request, String key) {
        String value = request.getParameter(key);
        return value == null ? null : id(value, key);
    }

    @GetMapping("/lop-dieu-chinh")
    ResponseEntity<Collection<ClassItem>> list(HttpServletRequest request, @PathVariable String roundId) {
        long actor = require(request, true, PAGING);
        return headers(ResponseEntity.ok()).body(service.list(actor, id(roundId, "roundId"), page(request), size(request)));
    }

    @GetMapping(ROOT + "/phieu")
    ResponseEntity<Collection<Score>> scores(HttpServletRequest request, @PathVariable String roundId,
                                              @PathVariable String classRoundId) {
        long actor = require(request, false, PAGING);
        return headers(ResponseEntity.ok()).body(service.scores(actor, id(roundId, "roundId"),
                id(classRoundId, "classRoundId"), page(request), size(request)));
    }

    @GetMapping(BALLOT + "/dieu-chinh")
    ResponseEntity<Score> detail(HttpServletRequest request, @PathVariable String roundId,
                                 @PathVariable String classRoundId, @PathVariable String ballotId) {
        long actor = require(request, false, Set.of());
        return headers(ResponseEntity.ok()).body(service.detail(actor, target(roundId, classRoundId, ballotId)));
    }

    @GetMapping(BALLOT + "/lich-su-dieu-chinh")
    ResponseEntity<Collection<Entry>> history(HttpServletRequest request, @PathVariable String roundId,
            @PathVariable String classRoundId, @PathVariable String ballotId) {
        long actor = require(request, false, PAGING);
        return headers(ResponseEntity.ok()).body(service.history(actor, target(roundId, classRoundId, ballotId),
                page(request), size(request)));
    }

    @PostMapping(BALLOT + "/{operation:dieu-chinh|dinh-chinh}")
    ResponseEntity<Entry> save(HttpServletRequest request, @PathVariable String roundId, @PathVariable String classRoundId,
                               @PathVariable String ballotId, @PathVariable String operation) {
        long actor = require(request, true, Set.of());
        requireJson(request);
        var key = requireIdempotencyKey(request);
        var body = readObject(request, 16384, () -> DrlProblem.payloadTooLarge("Lệnh điều chỉnh quá lớn."));
        requireAllowedFields(body, "", Set.of("officeTotal", "reason", "supportingFileId"), "Cần đối tượng JSON.");
        var command = new Command(text(body.get("officeTotal")), text(body.get("reason")),
                id(text(body.get("supportingFileId")), "supportingFileId"), "dinh-chinh".equals(operation), key);
        var receipt = service.save(actor, target(roundId, classRoundId, ballotId), command);
        return headers(ResponseEntity.ok()).header("Idempotency-Replayed", Boolean.toString(receipt.replayed()))
                .body(receipt.entry());
    }

    @PostMapping(value = ROOT + "/to-trinh", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Upload> upload(HttpServletRequest request, @PathVariable String roundId, @PathVariable String classRoundId) {
        long actor = require(request, true, Set.of());
        var receipt = service.upload(actor, id(roundId, "roundId"), id(classRoundId, "classRoundId"),
                requireIdempotencyKey(request), () -> readPdf(request));
        return headers(ResponseEntity.ok()).header("Idempotency-Replayed", Boolean.toString(receipt.replayed()))
                .body(receipt.file());
    }

    private static PdfInput readPdf(HttpServletRequest request) {
        if (!(request instanceof MultipartHttpServletRequest multipart)
                || !multipart.getParameterMap().isEmpty()
                || multipart.getMultiFileMap().size() != 1 || multipart.getFiles("file").size() != 1) {
            throw DrlProblem.invalidField("file", "Chỉ gửi một tờ trình PDF.");
        }
        var file = multipart.getFiles("file").getFirst();
        if (file.isEmpty() || !MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(file.getContentType())
                || file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()) {
            throw DrlProblem.invalidField("file", "Tờ trình phải là tệp PDF có tên.");
        }
        if (file.getSize() > MAX_PDF) {
            throw DrlProblem.payloadTooLarge("Tờ trình vượt quá 10 MB.");
        }
        try {
            return new PdfInput(file.getOriginalFilename(), file.getBytes());
        } catch (IOException failure) {
            throw DrlProblem.invalidField("file", "Không đọc được tờ trình PDF.");
        }
    }

    @GetMapping(value = BALLOT + "/to-trinh/{fileId}", produces = MediaType.APPLICATION_PDF_VALUE)
    ResponseEntity<byte[]> download(HttpServletRequest request, @PathVariable String roundId,
            @PathVariable String classRoundId, @PathVariable String ballotId, @PathVariable String fileId) {
        long actor = require(request, false, Set.of());
        var pdf = service.download(actor, target(roundId, classRoundId, ballotId), id(fileId, "fileId"));
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"to-trinh.pdf\"")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox").body(pdf.bytes());
    }
}
