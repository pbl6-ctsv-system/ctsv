package pbl6.ctsv.mghp.service.backpay;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.backpay.BackpayExport;
import pbl6.ctsv.mghp.mapper.backpay.BackpayWorkbook;
import pbl6.ctsv.mghp.repository.backpay.BackpayRepository;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.service.backpay.BackpayReads.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BackpayExportService {

    public final BackpayService service;

    public final BackpayReads reads;

    public final BackpayRepository backpayRepository;

    public final AuthAccess auth;

    public BackpayExportService(BackpayService service, BackpayReads reads, BackpayRepository backpayRepository,
            AuthAccess auth) {
        this.service = service;
        this.reads = reads;
        this.backpayRepository = backpayRepository;
        this.auth = auth;
    }

    public record Created(Map<String, Object> body, boolean created) {
    }

    public Created create(AuthAccess.Principal principal, long round, JsonNode body) {
        IntakeRules.shape(body, Set.of("operationId", "records"));
        var op = IntakeRules.operation(body.get("operationId"));
        var records = body.get("records");
        if (!records.isArray() || records.isEmpty() || records.size() > 100)
            throw IntakeProblem.invalid("records");
        var requested = new TreeMap<Long, Integer>();
        for (var item : records) {
            IntakeRules.shape(item, Set.of("studentId", "revision"));
            long id = IntakeRules.id(item.get("studentId"), "studentId");
            var rev = item.get("revision");
            if (!rev.isIntegralNumber() || !rev.canConvertToInt() || rev.intValue() < 1
                    || requested.put(id, rev.intValue()) != null)
                throw IntakeProblem.invalid("records");
        }
        return service.authorized(principal, actor -> {
            backpayRepository.operationLock(op);
            String requestHash = reads.hash(Arrays.asList(round, actor.userId(), requested));
            var old = backpayRepository.operation(op);
            if (old != null) {
                if (!old.requestHash.equals(requestHash))
                    throw IntakeProblem.conflict("BACKPAY_EXPORT_CONFLICT");
                return new Created(metadata(old), false);
            }
            var roundData = backpayRepository.round(round);
            // Acquire student locks in stable order before source reads; all writes are
            // local SQL.
            for (long student : requested.keySet())
                backpayRepository.studentLock(student);
            var snapshots = new ArrayList<Map<String, Object>>();
            for (var selected : requested.entrySet()) {
                var c = backpayRepository.confirmation(round, selected.getKey());
                if (c == null || !Objects.equals(c.revision, selected.getValue()))
                    throw IntakeProblem.conflict("BACKPAY_CONFIRMATION_CHANGED");
                var current = reads.detail(round, c.studentId);
                if (!current.sourceHash().equals(c.sourceHash))
                    throw IntakeProblem.conflict("BACKPAY_CONFIRMATION_CHANGED");
                var periodRows = backpayRepository.periods(c.id);
                if (periodRows.isEmpty())
                    throw IntakeProblem.conflict("BACKPAY_CONFIRMATION_CHANGED");
                @SuppressWarnings("unchecked")
                var terms = (List<Map<String, Object>>) current.body().get("terms");
                for (var period : periodRows)
                    if (terms.stream()
                        .noneMatch(t -> t.get("semesterId").equals(period.semesterId.toString())
                                && Boolean.TRUE.equals(t.get("eligible"))))
                        throw IntakeProblem.conflict("BACKPAY_CONFIRMATION_CHANGED");
                snapshots.add(values("studentId", c.studentId.toString(), "revision", c.revision, "note", c.note,
                        "actorId", c.actorId.toString(), "actorName",
                        reads.tree(c.sourceJson).path("actorName").asText(c.actorId.toString()), "confirmedAt",
                        c.confirmedAt, "source", reads.tree(c.sourceJson), "periods",
                        periodRows.stream().map(r -> reads.tree(r.dataJson)).toList()));
            }
            var e = new BackpayExport();
            e.code = "TL-" + LocalDate.now(service.clock) + "-"
                    + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            e.operationId = op;
            e.roundId = round;
            e.actorId = actor.userId();
            e.exportedAt = service.clock.instant().atOffset(ZoneOffset.UTC);
            e.requestHash = requestHash;
            e.dataJson = reads.write(values("code", e.code, "round", reads.source(roundData), "actorName",
                    auth.accountLabel(principal), "exportedAt", e.exportedAt, "records", snapshots));
            e.dataHash = reads.hash(reads.tree(e.dataJson));
            backpayRepository.save(e);
            backpayRepository.audit(actor.userId(), "MGHP_BACKPAY_EXPORT", "mghp_truy_linh_lan_xuat", e.id, 1,
                    e.dataHash);
            return new Created(metadata(e), true);
        });
    }

    public Map<String, Object> metadata(BackpayExport e) {
        var tree = reads.tree(e.dataJson);
        int periods = 0;
        for (var r : tree.path("records"))
            periods += r.path("periods").size();
        return values("id", e.id.toString(), "code", e.code, "roundId", e.roundId.toString(), "exportedAt",
                e.exportedAt, "actorId", e.actorId.toString(), "actorName", tree.path("actorName").asText(),
                "studentCount", tree.path("records").size(), "periodCount", periods, "dataHash", e.dataHash,
                "downloadUrl", "/api/ctsv/mghp/quan-ly/truy-linh/lan-xuat/" + e.id + "/tep");
    }

    public Map<String, Object> list(AuthAccess.Principal principal, long round, int page, int size) {
        return service.authorized(principal, a -> {
            backpayRepository.existingRound(round);
            return reads.page(backpayRepository.exports(round, page, size).stream().map(this::metadata).toList(), page,
                    size, backpayRepository.countTruyLinhLanXuatForBackpayExportList(round));
        });
    }

    public record Download(String filename, byte[] bytes) {
    }

    public Download download(AuthAccess.Principal principal, long id) {
        var frozen = service.authorized(principal, a -> {
            var e = backpayRepository.export(id);
            if (!reads.hash(reads.tree(e.dataJson)).equals(e.dataHash))
                throw new IntakeProblem(503, "BACKPAY_SOURCE_UNAVAILABLE", "exportId");
            return new AbstractMap.SimpleImmutableEntry<>(e.code, e.dataJson);
        });
        return new Download(frozen.getKey() + ".xlsx", BackpayWorkbook.write(reads.tree(frozen.getValue())));
    }

}
