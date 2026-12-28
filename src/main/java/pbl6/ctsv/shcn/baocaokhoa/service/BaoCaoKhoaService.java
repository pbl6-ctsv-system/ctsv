package pbl6.ctsv.shcn.baocaokhoa.service;

import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot.Source;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;

public final class BaoCaoKhoaService {
    private final TransactionTemplate readTx, writeTx;
    private final FoundationAccess identity;
    private final ShcnParticipantRolePort roles;
    private final XemLichRepository participants;
    private final BaoCaoKhoaRepository repo;
    private final MauRepository templates;
    private final BaoCaoKhoaSnapshot snapshot;
    private final Clock clock;

    public BaoCaoKhoaService(PlatformTransactionManager manager, FoundationAccess identity,
            ShcnParticipantRolePort roles, XemLichRepository participants, BaoCaoKhoaRepository repo,
            MauRepository templates, BaoCaoKhoaSnapshot snapshot, Clock clock) {
        readTx = new TransactionTemplate(manager);
        readTx.setReadOnly(true);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        writeTx = new TransactionTemplate(manager);
        writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.identity = identity;
        this.roles = roles;
        this.participants = participants;
        this.repo = repo;
        this.templates = templates;
        this.snapshot = snapshot;
        this.clock = clock;
    }

    private record Actor(FoundationAccess.Identity who, Permissions permissions, Set<String> read,
            Set<String> prepare, long source) {
    }

    private <T> T execute(AuthAccess.Principal principal, boolean write, Function<Actor, T> action) {
        return (write ? writeTx : readTx).execute(status -> {
            var who = identity.identify(principal, true);
            var permissions = repo.permissions(who);
            if (write ? !permissions.prepare() : !permissions.read())
                throw new BaoCaoKhoaFailure(403, "FORBIDDEN");
            var read = new HashSet<>(
                    permissions.read() ? roles.resolveFacultyRoleScopes(who.userId(), READ) : Set.<String>of());
            if (permissions.read())
                read.addAll(repo.headScopes(who));
            long source = participants.source();
            var prepare = new HashSet<>(
                    permissions.prepare() ? roles.resolveFacultyRoleScopes(who.userId(), PREPARE)
                            : Set.<String>of());
            if (!prepare.isEmpty())
                prepare.retainAll(repo.secretaryScopes(who, source));
            return action.apply(new Actor(who, permissions, read, Set.copyOf(prepare), source));
        });
    }

    private void scope(Actor actor, String faculty, boolean write) {
        if (write ? !actor.prepare().contains(faculty)
                : !actor.read().contains(faculty) && !actor.permissions().specialist())
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
    }

    private Context context(Actor actor, long dot, String faculty, boolean write) {
        scope(actor, faculty, write);
        var c = repo.context(actor.source(), dot, faculty);
        if (c == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        if (!"DA_PHAT_HANH".equals(c.trangThaiDot()))
            throw new BaoCaoKhoaFailure(write ? 409 : 404, write ? "SHCN_DOT_CHUA_PHAT_HANH" : "NOT_FOUND");
        return c;
    }

    private void visible(Actor actor, BaoCaoKhoa row) {
        if (row == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        scope(actor, row.getMaKhoa(), false);
        if (!BaoCaoKhoaVisibility.allowed(row.getTrangThai(), actor.read().contains(row.getMaKhoa()),
                actor.prepare().contains(row.getMaKhoa()), actor.permissions().specialist()))
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
    }

    public Contexts contexts(AuthAccess.Principal principal, Runnable validation) {
        return execute(principal, false, actor -> {
            validation.run();
            return new Contexts(repo.contexts(actor.source(), actor.read(), actor.permissions().specialist()));
        });
    }

    public Progress progress(AuthAccess.Principal principal, Supplier<Long> dot, Supplier<String> faculty) {
        return execute(principal, false, actor -> {
            var c = context(actor, dot.get(), faculty.get(), false);
            if (!actor.prepare().contains(c.maKhoa()))
                visible(actor, repo.find(c.dotId(), c.maKhoa(), false));
            return progress(c, repo.sources(actor.source(), c.dotId(), c.maKhoa(), false));
        });
    }

    private Progress progress(Context c, List<Source> sources) {
        var ids = new HashSet<Long>();
        var classrooms = new HashSet<String>();
        var classes = new ArrayList<Lop>();
        int completed = 0;
        for (var row : sources) {
            if (row.lichHopId() <= 0 || !ids.add(row.lichHopId()) || !classrooms.add(row.maLop()))
                throw BaoCaoKhoaFailure.unavailable();
            if ("HOAN_TAT".equals(row.trangThai()))
                completed++;
            classes.add(new Lop(Long.toString(row.lichHopId()),
                    row.bienBanId() == null ? null : row.bienBanId().toString(), row.maLop(),
                    row.facts().path("tenLop").isTextual() ? row.facts().path("tenLop").asText() : null,
                    row.trangThai()));
        }
        int total = classes.size();
        return new Progress(Long.toString(c.dotId()), c.maKhoa(), total, completed,
                BaoCaoKhoaSnapshot.percentage(completed, total),
                completed + "/" + total + " lớp đã có biên bản", total > 0 && completed == total, classes);
    }

    public Detail get(AuthAccess.Principal principal, Supplier<Long> dot, Supplier<String> faculty) {
        return execute(principal, false, actor -> {
            var c = context(actor, dot.get(), faculty.get(), false);
            var row = repo.find(c.dotId(), c.maKhoa(), false);
            visible(actor, row);
            return detail(actor, c, row);
        });
    }

    public Detail create(AuthAccess.Principal principal, Supplier<Long> dot, Supplier<String> faculty) {
        return execute(principal, true, actor -> {
            var c = context(actor, dot.get(), faculty.get(), true);
            var sources = repo.sources(actor.source(), c.dotId(), c.maKhoa(), true);
            if (repo.find(c.dotId(), c.maKhoa(), true) != null)
                throw new BaoCaoKhoaFailure(409, "SHCN_BAO_CAO_KHOA_DA_TON_TAI");
            var progress = progress(c, sources);
            if (!progress.duDieuKienLapBaoCao())
                throw BaoCaoKhoaFailure.incomplete(progress);
            var secretary = roles.resolveStaffIdentity(actor.who().userId())
                    .orElseThrow(BaoCaoKhoaFailure::unavailable);
            if (secretary.userId() != actor.who().userId() || secretary.maCb() == null
                    || secretary.maCb().isBlank())
                throw BaoCaoKhoaFailure.unavailable();
            var template = templates.find(c.dotId());
            if (template == null || !"DA_KHOA".equals(template.state()))
                throw BaoCaoKhoaFailure.unavailable();
            var administrative = templates.administrative(template);
            var summary = snapshot.build(
                    BaoCaoKhoaSnapshot.meetingNumber(administrative.lanSinhHoat(), c.lanSinhHoatMacDinh()),
                    administrative.canCuThongBao(), sources);
            var now = OffsetDateTime.now(clock);
            long id = repo.create(c, secretary.maCb(), summary, now);
            repo.forwardAllOriginals(c.dotId(), c.maKhoa(), actor.who().userId(), now);
            repo.audit(actor.who().userId(), id, "SHCN_BAO_CAO_KHOA_TAO_NHAP");
            var saved = repo.find(id, false);
            if (saved == null)
                throw BaoCaoKhoaFailure.unavailable();
            return detail(actor, c, saved);
        });
    }

    private BaoCaoKhoa editable(Actor actor, long id) {
        var row = repo.find(id, true);
        if (row == null)
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
        context(actor, row.getMaDot(), row.getMaKhoa(), true);
        if (!"DANG_SOAN".equals(row.getTrangThai()))
            throw new BaoCaoKhoaFailure(409, "SHCN_BAO_CAO_KHOA_DA_KHOA");
        return row;
    }

    private void version(BaoCaoKhoa row, byte[] expected) {
        if (expected == null || !Arrays.equals(expected, row.getPhienBanGhi()))
            throw new BaoCaoKhoaFailure(409, "VERSION_CONFLICT");
    }

    public Detail update(AuthAccess.Principal principal, Supplier<Long> id, Supplier<Update> input) {
        return execute(principal, true, actor -> {
            var row = editable(actor, id.get());
            var command = input.get();
            version(row, command.version());
            repo.update(row.getId(), command.version(), command.mucIiNoiDung(), OffsetDateTime.now(clock));
            repo.audit(actor.who().userId(), row.getId(), "SHCN_BAO_CAO_KHOA_LUU_MUC_II");
            var saved = repo.find(row.getId(), false);
            if (saved == null)
                throw BaoCaoKhoaFailure.unavailable();
            return detail(actor, context(actor, row.getMaDot(), row.getMaKhoa(), true), saved);
        });
    }

    public Originals originals(AuthAccess.Principal principal, Supplier<Long> id, Runnable validation) {
        return execute(principal, false, actor -> {
            validation.run();
            var row = repo.find(id.get(), false);
            visible(actor, row);
            context(actor, row.getMaDot(), row.getMaKhoa(), false);
            return originals(row);
        });
    }

    private Originals originals(BaoCaoKhoa row) {
        return new Originals(row.getId().toString(), token(row),
                repo.originals(row.getMaDot(), row.getMaKhoa()));
    }

    public Originals select(AuthAccess.Principal principal, Supplier<Long> id, Supplier<Select> input) {
        return execute(principal, true, actor -> {
            var row = editable(actor, id.get());
            var command = input.get();
            version(row, command.version());
            var allowed = new HashSet<Long>();
            for (var original : repo.originals(row.getMaDot(), row.getMaKhoa()))
                allowed.add(Long.parseLong(original.kienNghiId()));
            var seen = new HashSet<Long>();
            for (var item : command.items()) {
                if (!seen.add(item.kienNghiId()))
                    throw BaoCaoKhoaFailure.invalid("items.kienNghiId");
                if (!allowed.contains(item.kienNghiId()))
                    throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
            }
            if (command.items().isEmpty())
                return originals(row);
            var now = OffsetDateTime.now(clock);
            repo.touch(row.getId(), command.version(), now);
            for (var item : command.items())
                repo.select(row.getMaDot(), row.getMaKhoa(), item, actor.who().userId(), now);
            repo.audit(actor.who().userId(), row.getId(), "SHCN_BAO_CAO_KHOA_LOC_KIEN_NGHI");
            var saved = repo.find(row.getId(), false);
            if (saved == null)
                throw BaoCaoKhoaFailure.unavailable();
            return originals(saved);
        });
    }

    private Detail detail(Actor actor, Context c, BaoCaoKhoa row) {
        return new Detail(row.getId().toString(), row.getMaDot().toString(), row.getMaKhoa(), c.tenKhoa(),
                c.tenDot(), c.maHocKy(), c.tenHocKy(), c.namHoc(), row.getMaThuKyKhoa(), row.getMaTruongKhoa(),
                BaoCaoKhoaSnapshot.resolved(repo.object(row.getMucITongHop()), c),
                repo.content(row.getMucIiNoiDung()), row.getTrangThai(), token(row), row.getMaHoSoTaiLieu(),
                row.getNgayGuiCtsv(), actor.prepare().contains(row.getMaKhoa())
                        && "DANG_SOAN".equals(row.getTrangThai()) && "DA_PHAT_HANH".equals(c.trangThaiDot()));
    }

    private static String token(BaoCaoKhoa row) {
        byte[] version = row.getPhienBanGhi();
        if (version == null || version.length != 8)
            throw BaoCaoKhoaFailure.unavailable();
        return Base64.getEncoder().encodeToString(version);
    }
}
