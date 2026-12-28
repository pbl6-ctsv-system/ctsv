package pbl6.ctsv.shcn.bienbanlop.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StudentClassIdentity;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;

public final class BienBanLopService {
    private final TransactionTemplate readTx, writeTx;
    private final FoundationAccess access;
    private final ShcnParticipantRolePort roles;
    private final XemLichRepository participants;
    private final BienBanLopRepository repo;
    private final MauRepository templates;
    private final BienBanLopValidator validator;
    private final Clock clock;

    public BienBanLopService(PlatformTransactionManager manager, FoundationAccess access,
            ShcnParticipantRolePort roles, XemLichRepository participants, BienBanLopRepository repo,
            MauRepository templates, BienBanLopValidator validator, Clock clock) {
        readTx = new TransactionTemplate(manager);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        readTx.setReadOnly(true);
        writeTx = new TransactionTemplate(manager);
        writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.access = access;
        this.roles = roles;
        this.participants = participants;
        this.repo = repo;
        this.templates = templates;
        this.validator = validator;
        this.clock = clock;
    }

    private record Actor(FoundationAccess.Identity who, XemLichDtos.Grants grants) {
    }

    private <T> T execute(AuthAccess.Principal p, boolean write, Function<Actor, T> action) {
        return (write ? writeTx : readTx).execute(status -> {
            var who = access.identify(p, true);
            var grants = participants.permissions(who);
            if (write ? who.studentId() == null || !grants.president() || !grants.presidentManage()
                    : !grants.has(READ))
                throw new BienBanLopFailure(403, "FORBIDDEN");
            return action.apply(new Actor(who, grants));
        });
    }

    private Scope scope(Actor actor, Collection<String> semesters) {
        long user = actor.who().userId();
        var g = actor.grants();
        var students = new LinkedHashMap<String, StudentClassIdentity>();
        if (actor.who().studentId() != null && g.president() && g.presidentManage()) {
            for (String semester : semesters)
                roles.resolveStudentClass(user, semester).ifPresent(s -> {
                    if (s.userId() != user || s.studentId() != actor.who().studentId() || s.maLop() == null
                            || s.maLop().isBlank())
                        throw BienBanLopFailure.unavailable();
                    if (s.laLopTruong())
                        students.put(semester, s);
                });
        }
        String teacher = null;
        Set<String> classes = Set.of();
        if (g.lecturerRead()) {
            var staff = roles.resolveStaffIdentity(user);
            if (staff.isPresent()) {
                if (staff.get().userId() != user || staff.get().maCb() == null || staff.get().maCb().isBlank())
                    throw BienBanLopFailure.unavailable();
                teacher = staff.get().maCb();
                classes = roles.resolveCurrentActiveHomeroomClasses(teacher);
            }
        }
        Set<String> faculties = g.faculty().contains(READ) ? participants.secretaryMinutesScopes(actor.who())
                : Set.of();
        return new Scope(false, faculties, teacher, classes, students, g.presidentManage());
    }

    public Page list(AuthAccess.Principal p, Supplier<Query> input) {
        return execute(p, false, actor -> {
            Query q = input.get();
            long source = participants.source();
            var semesters = actor.who().studentId() == null ? List.<String>of()
                    : participants.semesters(source,
                            new XemLichDtos.Query(null, q.dotId(), XemLichDtos.Mode.TAT_CA, 0, 25));
            Scope scope = scope(actor, semesters);
            var data = repo.page(source, scope, q);
            if (data.ids().size() > q.size() || new HashSet<>(data.ids()).size() != data.ids().size())
                throw BienBanLopFailure.unavailable();
            var items = new ArrayList<Item>();
            for (long id : data.ids()) {
                var c = repo.context(source, id, false);
                if (c == null || !scope.visible(c, q.cheDo()))
                    throw BienBanLopFailure.unavailable();
                var b = repo.find(id, false);
                var facts = b == null ? c.facts() : repo.object(b.getThongTinChot());
                String state = b == null ? "CHUA_LAP" : b.getTrangThai(), kind = scope.kind(c);
                if (q.dotId() != null && q.dotId() != c.dotId()
                        || q.maKhoa() != null && !q.maKhoa().equals(c.maKhoa())
                        || q.trangThai() != null && !q.trangThai().equals(state))
                    throw BienBanLopFailure.unavailable();
                items.add(new Item(b == null ? null : b.getId().toString(), Long.toString(id),
                        Long.toString(c.dotId()), state, version(b), text(facts, "tenDot"), c.maLop(),
                        text(facts, "tenLop"), c.maKhoa(), text(facts, "tenKhoa"), c.maGiaoVien(),
                        text(facts, "tenGiaoVien"),
                        facts.path("ngayHop").isNull() ? null : LocalDate.parse(facts.path("ngayHop").asText()),
                        editable(scope, c, b), kind, "HO_SO_BAN_GIAO".equals(kind)));
            }
            return new Page(items, q.page(), q.size(), data.total());
        });
    }

    public Detail get(AuthAccess.Principal p, Supplier<Long> id, Runnable validation) {
        return execute(p, false, actor -> {
            validation.run();
            var c = repo.context(participants.source(), id.get(), false);
            if (c == null || !"DA_PHAT_HANH".equals(c.trangThaiDot()))
                throw new BienBanLopFailure(404, "NOT_FOUND");
            var scope = scope(actor, List.of(c.maHocKy()));
            if (!scope.visible(c, XemLichDtos.Mode.TAT_CA))
                throw new BienBanLopFailure(404, "NOT_FOUND");
            return detail(c, repo.find(c.lichHopId(), false), scope);
        });
    }

    public Detail save(AuthAccess.Principal p, Supplier<Long> id, Supplier<Input> input) {
        return execute(p, true, actor -> {
            var c = repo.context(participants.source(), id.get(), true);
            if (c == null)
                throw new BienBanLopFailure(404, "NOT_FOUND");
            var scope = scope(actor, List.of(c.maHocKy()));
            if (!scope.president(c))
                throw new BienBanLopFailure(404, "NOT_FOUND");
            if (!"DA_PHAT_HANH".equals(c.trangThaiDot()))
                throw new BienBanLopFailure(409, "SHCN_DOT_CHUA_PHAT_HANH");
            var b = repo.find(c.lichHopId(), true);
            if (b != null && !"DANG_SOAN".equals(b.getTrangThai()))
                throw new BienBanLopFailure(409, "SHCN_BIEN_BAN_DA_KHOA");
            var command = input.get();
            if (b == null ? command.version() != null : !Arrays.equals(command.version(), b.getPhienBanGhi()))
                throw new BienBanLopFailure(409, "VERSION_CONFLICT");
            Template template = template(c, b);
            ObjectNode snapshot = b == null ? snapshot(c, template, scope.presidents().get(c.maHocKy()))
                    : repo.object(b.getThongTinChot());
            var content = validator.validate(command, template.muc(), snapshot, false);
            var now = OffsetDateTime.now(clock);
            long minutes;
            if (b == null)
                minutes = repo.create(c, Long.parseLong(template.id()), command, content, snapshot,
                        scope.presidents().get(c.maHocKy()).mssv(), now);
            else {
                minutes = b.getId();
                repo.update(minutes, command, content, now);
            }
            repo.syncOriginals(c, minutes, command, Long.toString(actor.who().userId()), now);
            repo.audit(actor.who().userId(), minutes);
            var saved = repo.find(c.lichHopId(), false);
            if (saved == null)
                throw BienBanLopFailure.unavailable();
            return detail(c, saved, scope);
        });
    }

    private Template template(Context c, BienBanLop b) {
        var t = templates.find(c.dotId());
        if (t == null || !"DA_KHOA".equals(t.state()) || b != null && (!b.getMaDot().equals(c.dotId())
                || !b.getMaKhoa().equals(c.maKhoa()) || !b.getMaMau().equals(t.id())))
            throw BienBanLopFailure.unavailable();
        return new Template(t.id().toString(), t.name(), templates.sections(t.id()),
                templates.administrative(t));
    }

    private ObjectNode snapshot(Context c, Template template, StudentClassIdentity president) {
        var facts = c.facts().deepCopy();
        if (president == null) {
            var candidates = roles.findActiveClassPresidentsByClasses(c.maHocKy(), List.of(c.maLop()))
                    .getOrDefault(c.maLop(), List.of());
            if (candidates.size() == 1) {
                facts.put("mssvLopTruong", candidates.getFirst().mssv());
                facts.put("tenLopTruong", candidates.getFirst().hoTen());
            } else {
                facts.putNull("mssvLopTruong");
                facts.putNull("tenLopTruong");
            }
        } else {
            facts.put("mssvLopTruong", president.mssv());
            facts.put("tenLopTruong", president.hoTen());
        }
        facts.set("cauHinhHanhChinh", repo.object(repo.encode(template.cauHinhHanhChinh())));
        return facts;
    }

    private Detail detail(Context c, BienBanLop b, Scope scope) {
        Template t = template(c, b);
        var facts = b == null ? snapshot(c, t, scope.presidents().get(c.maHocKy()))
                : repo.object(b.getThongTinChot());
        var sv = new ArrayList<KienNghiDTO>();
        var gv = new ArrayList<KienNghiDTO>();
        if (b != null)
            for (var k : repo.originals(b.getId()))
                ("SINH_VIEN".equals(k.getLoaiNguoiDeXuat()) ? sv : gv)
                        .add(new KienNghiDTO(k.getId().toString(), k.getNoiDung()));
        ObjectNode content = b == null ? validator.validate(
                new Input(null, null, null, null, facts.objectNode(), List.of(), List.of()), t.muc(), facts,
                false) : repo.object(b.getNoiDung());
        String kind = scope.kind(c);
        return new Detail(b == null ? null : b.getId().toString(), Long.toString(c.lichHopId()),
                Long.toString(c.dotId()), c.maKhoa(), b == null ? "CHUA_LAP" : b.getTrangThai(), version(b),
                facts, t, b == null ? null : b.getTongSoSv(), b == null ? null : b.getSoSvCoMat(),
                b == null ? null : b.getSoSvVangMat(), content, sv, gv, editable(scope, c, b), kind,
                "HO_SO_BAN_GIAO".equals(kind));
    }

    private static String text(ObjectNode n, String field) {
        return n.path(field).isNull() ? null : n.path(field).asText();
    }

    private static String version(BienBanLop b) {
        return b == null ? null : Base64.getEncoder().encodeToString(b.getPhienBanGhi());
    }

    private static boolean editable(Scope s, Context c, BienBanLop b) {
        return s.prepare() && s.president(c) && "DA_PHAT_HANH".equals(c.trangThaiDot())
                && (b == null || "DANG_SOAN".equals(b.getTrangThai()));
    }
}
