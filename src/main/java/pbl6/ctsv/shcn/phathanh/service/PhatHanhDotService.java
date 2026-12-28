package pbl6.ctsv.shcn.phathanh.service;

import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnManagementAccess;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.reference.DotReference;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.*;
import pbl6.ctsv.shcn.phathanh.exception.PhatHanhFailure;
import pbl6.ctsv.shcn.phathanh.repository.*;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;

public final class PhatHanhDotService {
    private static final List<String> GROUPS = List.of("GVCN", "LOP_TRUONG", "SINH_VIEN");
    private final ShcnManagementAccess permissions;
    private final TransactionTemplate tx;
    private final FoundationAccess access;
    private final DotRepository dots;
    private final MauRepository templates;
    private final MauRequests validator;
    private final DotReference audience;
    private final ShcnParticipantRolePort roles;
    private final PhatHanhRepository repo;
    private final ShcnNotificationWriter writer;
    private final Clock clock;

    public PhatHanhDotService(PlatformTransactionManager manager, FoundationAccess access, DotRepository dots,
            MauRepository templates, MauRequests validator, DotReference audience,
            ShcnParticipantRolePort roles, PhatHanhRepository repo, ShcnNotificationWriter writer, Clock clock,
            ShcnManagementAccess permissions) {
        this.permissions = permissions;
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.access = access;
        this.dots = dots;
        this.templates = templates;
        this.validator = validator;
        this.audience = audience;
        this.roles = roles;
        this.repo = repo;
        this.writer = writer;
        this.clock = clock;
    }

    private <T> T execute(AuthAccess.Principal principal, boolean publish,
            Function<FoundationAccess.Identity, T> action) {
        return tx.execute(s -> {
            var who = access.identify(principal, true);
            var decision = publish ? permissions.check(who.userId(), "shcn.dot.publish")
                    : permissions.check(who.userId(), "shcn.dot.manage", "shcn.dot.publish");
            if (!decision.allowed())
                throw PhatHanhFailure.authorization(decision);
            return action.apply(who);
        });
    }

    private record Plan(KiemTra check, List<ClassRow> rows, Map<String, List<Recipient>> recipients,
            String template, String semester) {
    }

    public KiemTra check(AuthAccess.Principal principal, LongSupplier id) {
        return execute(principal, false, a -> {
            long dot = id.getAsLong();
            return plan(dot, dots.find(dot, true)).check();
        });
    }

    private Plan plan(long dot, DotSinhHoat root) {
        var reasons = new ArrayList<String>();
        if ("DA_PHAT_HANH".equals(root.getTrangThai()))
            reasons.add("SHCN_DOT_DA_PHAT_HANH");
        else if (!"DA_DUYET_KY".equals(root.getTrangThai()))
            reasons.add("STATE_CONFLICT");
        if (!repo.verifiedNotice(dot))
            reasons.add("SHCN_THONG_BAO_CHUA_DUYET_KY");
        var rows = repo.classes(dot);
        if (rows.isEmpty() || rows.stream().anyMatch(r -> !r.scheduled()))
            reasons.add("SHCN_CHUA_DU_LICH_HOP");
        if (reasons.isEmpty() && dots.audienceChanged(dot, repo.source())) {
            var check = new KiemTra(Long.toString(dot),
                    Base64.getEncoder().encodeToString(root.getPhienBanGhi()), root.getTrangThai(), false,
                    List.of("SHCN_PHAM_VI_LOP_DA_THAY_DOI"), rows.size(), 0, List.of());
            return new Plan(check, rows, Map.of(), null, null);
        }
        var template = templates.find(dot);
        boolean valid = template != null && "NHAP".equals(template.state());
        if (valid) {
            try {
                validator.validate(new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Draft(template.name(),
                        templates.sections(template.id()), templates.administrative(template)));
            } catch (DotFailure e) {
                valid = false;
            }
        }
        if (!valid)
            reasons.add("SHCN_CHUA_CO_MAU_BIEN_BAN");
        var codes = rows.stream().map(ClassRow::maLop).toList();
        var presidents = roles.findActiveClassPresidentsByClasses(root.getMaHocKy(), codes);
        var errors = new ArrayList<LopLoi>();
        var recipients = new LinkedHashMap<String, LinkedHashMap<Long, Recipient>>();
        for (var row : rows) {
            // A participant can have multiple role rows, but only distinct people count as presidents.
            var leaders = presidents.getOrDefault(row.maLop(), List.of()).stream()
                    .filter(p -> row.maLop().equals(p.maLop()))
                    .map(ShcnParticipantRolePort.ClassPresidentIdentity::userId).distinct().toList();
            boolean missingTeacher = row.teacherUser() == null, missingLeader = leaders.isEmpty(),
                    duplicate = leaders.size() > 1;
            if (missingTeacher || missingLeader || duplicate)
                errors.add(new LopLoi(row.maLop(), row.tenLop(), row.maKhoa(), missingTeacher, missingLeader,
                        duplicate));
            var people = new LinkedHashMap<Long, Recipient>();
            if (!missingTeacher)
                people.put(row.teacherUser(), new Recipient(row.teacherUser(), "GVCN"));
            if (leaders.size() == 1)
                people.putIfAbsent(leaders.getFirst(), new Recipient(leaders.getFirst(), "LOP_TRUONG"));
            recipients.put(row.maLop(), people);
        }
        // A missing president is reported so the faculty can follow up. Existing
        // teachers and eligible students still receive the published schedule.
        if (errors.stream().anyMatch(e -> e.thieuTaiKhoanGvcn() || e.trungLopTruong()))
            reasons.add("SHCN_THIEU_TAI_KHOAN_PHAT_HANH");
        var members = audience.projection(root.getMaHocKy()).members().stream().map(r -> r.member())
                .filter(m -> recipients.containsKey(m.classCode())).toList();
        var accounts = repo.studentAccounts(members.stream().map(m -> m.studentId()).distinct().toList());
        var missing = new HashSet<Long>();
        for (var student : members) {
            var user = accounts.get(student.studentId());
            if (user == null)
                missing.add(student.studentId());
            else
                recipients.get(student.classCode()).putIfAbsent(user, new Recipient(user, "SINH_VIEN"));
        }
        var groups = new LinkedHashMap<String, List<Recipient>>();
        recipients.forEach((code, people) -> groups.put(code, List.copyOf(people.values())));
        var result = new KiemTra(Long.toString(dot), Base64.getEncoder().encodeToString(root.getPhienBanGhi()),
                root.getTrangThai(), reasons.isEmpty(), List.copyOf(reasons), rows.size(), missing.size(),
                List.copyOf(errors));
        return new Plan(result, rows, groups, template == null ? null : template.name(),
                repo.semesterName(root.getMaHocKy()));
    }

    public PhatHanh publish(AuthAccess.Principal principal, LongSupplier id, Supplier<byte[]> token) {
        return execute(principal, true, actor -> {
            long dot = id.getAsLong();
            byte[] expected = token.get();
            var root = dots.find(dot, true);
            if ("DA_PHAT_HANH".equals(root.getTrangThai()))
                throw new PhatHanhFailure(409, "SHCN_DOT_DA_PHAT_HANH");
            if (expected == null || expected.length != 8 || !Arrays.equals(expected, root.getPhienBanGhi()))
                throw new PhatHanhFailure(409, "VERSION_CONFLICT");
            var plan = plan(dot, root);
            if (!plan.check().duocPhatHanh()) {
                String reason = plan.check().lyDo().getFirst();
                throw new PhatHanhFailure(409, reason,
                        reason.equals("SHCN_THIEU_TAI_KHOAN_PHAT_HANH") ? plan.check().lopLoi() : List.of());
            }
            var decision = permissions.check(actor.userId(), "shcn.dot.publish");
            if (!decision.allowed())
                throw PhatHanhFailure.authorization(decision);
            var now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
            repo.lockTemplate(dot, now);
            long first = 0, total = 0;
            for (var row : plan.rows()) {
                var people = plan.recipients().get(row.maLop());
                String title = "Lịch SHCN · " + row.maLop() + " · " + root.getTenDot();
                long notice = writer.write(dot, actor.userId(), row, people, root.getTenDot(), plan.semester(),
                        plan.template(), title, now);
                if (first == 0)
                    first = notice;
                total += people.size();
            }
            repo.publish(dot, expected, actor.principal().accountId().toString(), first, now);
            repo.audit(actor.userId(), dot, now);
            return new PhatHanh(Long.toString(dot), "DA_PHAT_HANH", now.toInstant().toString(),
                    Long.toString(first), plan.rows().size(), total, plan.check().soSinhVienChuaCoTaiKhoan());
        });
    }

    public TienDo progress(AuthAccess.Principal principal, LongSupplier id, Supplier<String> faculty,
            Supplier<String> classroom) {
        return execute(principal, false, actor -> {
            long dot = id.getAsLong();
            String k = faculty.get(), c = classroom.get();
            var root = dots.find(dot, true);
            var rows = "DA_PHAT_HANH".equals(root.getTrangThai()) ? repo.progress(dot, k, c)
                    : List.<ProgressRow>of();
            var byClass = new LinkedHashMap<String, List<ProgressRow>>();
            for (var row : rows)
                byClass.computeIfAbsent(row.maLop(), ignored -> new ArrayList<>()).add(row);
            var classes = new ArrayList<ClassProgress>();
            byClass.forEach((code, items) -> {
                var sample = items.getFirst();
                classes.add(
                        new ClassProgress(code, sample.tenLop(), sample.maKhoa(), sum(items), groups(items)));
            });
            return new TienDo(Long.toString(dot), root.getTrangThai(), sum(rows), groups(rows),
                    List.copyOf(classes));
        });
    }

    private static Counts sum(List<ProgressRow> rows) {
        return rows.stream().map(r -> new Counts(r.total(), r.delivered(), r.read())).reduce(Counts.zero(),
                Counts::plus);
    }

    private static List<CountsByGroup> groups(List<ProgressRow> rows) {
        return GROUPS.stream().map(g -> {
            var n = sum(rows.stream().filter(r -> g.equals(r.group())).toList());
            return new CountsByGroup(g, n.tongSoNguoiNhan(), n.soDaChuyenThanhCong(), n.soDaDoc());
        }).toList();
    }
}
