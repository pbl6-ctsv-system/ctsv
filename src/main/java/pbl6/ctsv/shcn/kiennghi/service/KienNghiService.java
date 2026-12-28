package pbl6.ctsv.shcn.kiennghi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;
import pbl6.ctsv.shcn.kiennghi.excel.KienNghiExcelExporter;
import pbl6.ctsv.shcn.kiennghi.reference.KienNghiUnitReferencePort;
import pbl6.ctsv.shcn.kiennghi.repository.KienNghiRepository;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;

public final class KienNghiService {
    private final TransactionTemplate readTx, writeTx;
    private final FoundationAccess identity;
    private final ShcnRecommendationAccess access;
    private final KienNghiRepository repo;
    private final KienNghiUnitReferencePort units;
    private final ObjectMapper json;
    private final KienNghiExcelExporter excel;
    private final Clock clock;

    public KienNghiService(PlatformTransactionManager tx, FoundationAccess identity,
            ShcnRecommendationAccess access, KienNghiRepository repo, KienNghiUnitReferencePort units,
            ObjectMapper json, KienNghiExcelExporter excel, Clock clock) {
        readTx = new TransactionTemplate(tx);
        readTx.setReadOnly(true);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        writeTx = new TransactionTemplate(tx);
        writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.identity = identity;
        this.access = access;
        this.repo = repo;
        this.units = units;
        this.json = json;
        this.excel = excel;
        this.clock = clock;
    }

    private record Actor(long user, long source) {
    }

    private <T> T execute(AuthAccess.Principal principal, boolean write, Function<Actor, T> work) {
        return (write ? writeTx : readTx).execute(status -> {
            var who = identity.identify(principal, true);
            var decision = access.check(who.userId());
            if (!decision.allowed())
                throw KienNghiFailure.authorization(decision);
            return work.apply(new Actor(who.userId(), units.source()));
        });
    }

    private long round(Actor actor, Supplier<Long> dot, boolean write) {
        long id = dot.get();
        if (id <= 0)
            throw KienNghiFailure.invalid("dotId");
        if (!repo.round(actor.source(), id, write))
            throw new KienNghiFailure(404, "NOT_FOUND");
        return id;
    }

    public PublishedRounds publishedRounds(AuthAccess.Principal principal, Runnable validation) {
        return execute(principal, false, actor -> {
            validation.run();
            return new PublishedRounds(repo.publishedRounds(actor.source()));
        });
    }

    public Units units(AuthAccess.Principal p, Runnable validation) {
        return execute(p, false, a -> {
            validation.run();
            return new Units(units.eligible(a.source()));
        });
    }

    public Progress progress(AuthAccess.Principal p, Supplier<Long> dot, Runnable validation) {
        return execute(p, false, a -> {
            validation.run();
            long id = round(a, dot, false);
            var rows = repo.receipts(a.source(), id);
            int received = (int) rows.stream().filter(r -> "HOAN_TAT_DA_GUI_CTSV".equals(r.trangThai()))
                    .count();
            return new Progress(Long.toString(id), rows.size(), received,
                    received + "/" + rows.size() + " khoa đã gửi báo cáo", rows);
        });
    }

    public Page list(AuthAccess.Principal p, Supplier<Long> dot, Supplier<Query> input) {
        return execute(p, false, a -> {
            var q = input.get();
            long id = round(a, dot, false);
            long count = repo.count(id, q);
            return new Page(items(a.source(), id, repo.list(id, q, true)), q.page(), q.size(),
                    Long.toString(count), (count + q.size() - 1) / q.size());
        });
    }

    private List<Item> items(long source, long dot, List<KienNghi> rows) {
        if (rows.isEmpty())
            return List.of();
        var names = units.names(source);
        var originals = repo.sources(source, dot);
        var parents = repo.parents(dot);
        var grouped = new HashMap<String, List<Source>>();
        for (var original : originals) {
            grouped.computeIfAbsent(original.kienNghiId(), k -> new ArrayList<>()).add(original);
            String parent = parents.get(original.kienNghiId());
            if (parent != null)
                grouped.computeIfAbsent(parent, k -> new ArrayList<>()).add(original);
        }
        var result = new ArrayList<Item>();
        for (var row : rows) {
            var codes = decode(row.getDsMaDonViLienQuan());
            var resolved = new ArrayList<UnitName>();
            for (var code : codes) {
                String name = names.get(code);
                if (name == null)
                    throw KienNghiFailure.unavailable();
                resolved.add(new UnitName(code, name));
            }
            result.add(new Item(row.getId().toString(), row.getMaDot().toString(), row.getLoaiBanGhi(),
                    row.getNoiDung(), row.getTrangThaiPhanLoai(),
                    row.getMaKienNghiTongHop() == null ? null : row.getMaKienNghiTongHop().toString(), codes,
                    List.copyOf(resolved),
                    List.copyOf(grouped.getOrDefault(row.getId().toString(), List.of()))));
        }
        return List.copyOf(result);
    }

    private List<String> decode(String value) {
        if (value == null)
            return List.of();
        try {
            var node = json.readTree(value);
            if (node == null || !node.isArray())
                throw KienNghiFailure.unavailable();
            var result = new ArrayList<String>();
            for (var n : node) {
                if (!n.isTextual())
                    throw KienNghiFailure.unavailable();
                result.add(n.textValue());
            }
            return List.copyOf(result);
        } catch (java.io.IOException e) {
            throw KienNghiFailure.unavailable();
        }
    }

    private String normalizedUnits(long source, List<String> input, boolean optional) {
        if (input == null) {
            if (optional)
                return null;
            throw KienNghiFailure.unit();
        }
        if (input.size() > 10)
            throw KienNghiFailure.unit();
        var allowed = new HashSet<String>();
        for (var unit : units.eligible(source))
            allowed.add(unit.ma());
        var codes = new LinkedHashSet<String>();
        for (var code : input) {
            if (code == null)
                throw KienNghiFailure.unit();
            String normalized = code.strip();
            if (normalized.isBlank() || !allowed.contains(normalized) || !codes.add(normalized))
                throw KienNghiFailure.unit();
        }
        if (codes.isEmpty())
            return null;
        try {
            String value = json.writeValueAsString(codes);
            if (value.length() > 300)
                throw KienNghiFailure.unit();
            return value;
        } catch (java.io.IOException e) {
            throw KienNghiFailure.unavailable();
        }
    }

    private List<Long> ids(List<Long> ids, int minimum, boolean merge) {
        if (ids == null || ids.size() < minimum || ids.stream().anyMatch(i -> i == null || i <= 0)
                || new HashSet<>(ids).size() != ids.size()) {
            if (merge)
                throw KienNghiFailure.conflict();
            throw KienNghiFailure.invalid("kienNghiIds");
        }
        return ids.stream().sorted().toList();
    }

    private KienNghi find(long dot, long id) {
        var row = repo.find(dot, id);
        if (row == null)
            throw new KienNghiFailure(404, "NOT_FOUND");
        return row;
    }

    private KienNghi summary(long dot, long id) {
        var row = find(dot, id);
        if (!"TONG_HOP".equals(row.getLoaiBanGhi()))
            throw KienNghiFailure.conflict();
        return row;
    }

    private String content(String value) {
        if (value == null || value.isBlank())
            throw KienNghiFailure.invalid("noiDungTongHop");
        return value;
    }

    private void validateAssignable(long roundId, List<Long> ids) {
        for (long id : ids) {
            if ("DA_GOP".equals(find(roundId, id).getTrangThaiPhanLoai())) {
                throw KienNghiFailure.conflict();
            }
        }
    }

    private void validateMergeCandidates(long roundId, List<Long> ids) {
        for (long id : ids) {
            // A missing merge candidate is a conflict, unlike a missing assignment target (404).
            var row = repo.find(roundId, id);
            if (row == null || !"GOC".equals(row.getLoaiBanGhi())
                    || "DA_GOP".equals(row.getTrangThaiPhanLoai()) || row.getMaKienNghiTongHop() != null) {
                throw KienNghiFailure.conflict();
            }
        }
    }

    public Items assign(AuthAccess.Principal p, Supplier<Long> dot, Supplier<Assign> input) {
        return execute(p, true, actor -> {
            var command = input.get();
            long roundId = round(actor, dot, true);
            var ids = ids(command.kienNghiIds(), 1, false);
            String codes = normalizedUnits(actor.source(), command.dsMaDonVi(), false);
            validateAssignable(roundId, ids);
            var now = OffsetDateTime.now(clock);
            for (long key : ids) {
                repo.assign(roundId, key, codes, actor.user(), now);
                repo.audit(actor.user(), key, "GAN_DON_VI_KIEN_NGHI");
            }
            return new Items(items(actor.source(), roundId, ids.stream().map(key -> find(roundId, key)).toList()));
        });
    }

    public Item merge(AuthAccess.Principal p, Supplier<Long> dot, Supplier<Merge> input) {
        return execute(p, true, actor -> {
            var command = input.get();
            long roundId = round(actor, dot, true);
            var ids = ids(command.kienNghiGocIds(), 2, true);
            String text = content(command.noiDungTongHop());
            String codes = normalizedUnits(actor.source(), command.dsMaDonVi(), true);
            validateMergeCandidates(roundId, ids);
            var now = OffsetDateTime.now(clock);
            long parent = repo.createSummary(roundId, text, codes, actor.user(), now);
            for (long key : ids)
                repo.mergeOriginal(roundId, key, parent, actor.user(), now);
            repo.audit(actor.user(), parent, "GOP_KIEN_NGHI");
            return items(actor.source(), roundId, List.of(find(roundId, parent))).getFirst();
        });
    }

    public Item edit(AuthAccess.Principal p, Supplier<Long> dot, Supplier<Long> key, Supplier<String> input) {
        return execute(p, true, a -> {
            String text = content(input.get());
            long id = round(a, dot, true);
            long parent = key.get();
            summary(id, parent);
            repo.editSummary(id, parent, text, a.user(), OffsetDateTime.now(clock));
            repo.audit(a.user(), parent, "SUA_KIEN_NGHI_TONG_HOP");
            return items(a.source(), id, List.of(find(id, parent))).getFirst();
        });
    }

    public Items split(AuthAccess.Principal p, Supplier<Long> dot, Supplier<Long> key, Runnable validation) {
        return execute(p, true, a -> {
            validation.run();
            long id = round(a, dot, true);
            long parent = key.get();
            summary(id, parent);
            var children = repo.children(id, parent);
            var ids = children.stream().map(KienNghi::getId).sorted().toList();
            var now = OffsetDateTime.now(clock);
            for (long child : ids)
                repo.restoreOriginal(id, child, parent, a.user(), now);
            repo.deleteSummary(id, parent);
            repo.audit(a.user(), parent, "TACH_GOP_KIEN_NGHI");
            return new Items(items(a.source(), id, ids.stream().map(child -> find(id, child)).toList()));
        });
    }

    public byte[] export(AuthAccess.Principal p, Supplier<Long> dot, Supplier<String> unit) {
        var snapshot = execute(p, true, a -> {
            String filter = unit.get();
            long id = round(a, dot, true);
            var rows = repo.list(id, Query.all(filter), false).stream()
                    .filter(r -> !"DA_GOP".equals(r.getTrangThaiPhanLoai())).toList();
            var result = items(a.source(), id, rows);
            repo.audit(a.user(), id, "XUAT_EXCEL_KIEN_NGHI");
            return result;
        });
        return excel.export(snapshot);
    }
}
