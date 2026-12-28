package pbl6.ctsv.shcn.lichhop.service;

import java.time.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnSchedulingAccess;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import pbl6.ctsv.shcn.lichhop.engine.LichHopSchedulerEngine;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import pbl6.ctsv.shcn.lichhop.port.*;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;
import pbl6.ctsv.shcn.lichhop.reference.LichHopReference;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository.Row;
import pbl6.ctsv.shcn.lichhop.validation.LichHopRequests.Lookup;
import static pbl6.ctsv.shcn.lichhop.exception.LichHopFailure.invalid;

public final class LichHopService {
    private static final Logger LOG = LoggerFactory.getLogger(LichHopService.class);

    public record Actor(FoundationAccess.Identity identity, Permissions permissions) {
    }

    public record Job(long roundId, String request, long actorId, AuthAccess.Principal accepted, LocalDate from,
            LocalDate until) {
    }

    private final TransactionTemplate tx, independent;
    private final FoundationAccess access;
    private final LichHopReference reference;
    private final DotRepository dots;
    private final LichHopRepository repo;
    private final GvcnTimetablePort teachers;
    private final RoomAllocationPort rooms;
    private final LichHopSchedulingProperties settings;
    private final ShcnSchedulingAccess permissions;
    private final Clock clock;
    private final Consumer<Job> dispatch;
    private final LichHopSchedulerEngine engine;

    public LichHopService(PlatformTransactionManager manager, FoundationAccess access,
            LichHopReference reference, DotRepository dots, LichHopRepository repo, GvcnTimetablePort teachers,
            RoomAllocationPort rooms, LichHopSchedulingProperties settings, Clock clock, Consumer<Job> dispatch,
            ShcnSchedulingAccess permissions) {
        this.permissions = permissions;
        this.access = access;
        this.reference = reference;
        this.dots = dots;
        this.repo = repo;
        this.teachers = teachers;
        this.rooms = rooms;
        this.settings = settings;
        this.clock = clock;
        this.dispatch = dispatch;
        engine = new LichHopSchedulerEngine(settings);
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        tx.setTimeout(60);
        independent = new TransactionTemplate(manager);
        independent.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setTimeout(240);
    }

    public <T> T execute(AuthAccess.Principal principal, boolean write, Function<Actor, T> command) {
        return tx.execute(status -> {
            var identity = access.identify(principal, true);
            var grants = permissions.require(identity.userId(), write);
            return command.apply(new Actor(identity, grants));
        });
    }

    public MeetingPage list(Actor actor, long roundId, Query query) {
        var root = dots.find(roundId, false);
        permissions.requireVisible(actor.permissions(), root.getTrangThai());
        var stats = repo.statistics(roundId, root.getTietUuTienDau(), root.getTietUuTienCuoi());
        var page = repo.page(roundId, reference.sourceId(), root.getTietUuTienDau(), root.getTietUuTienCuoi(),
                query);
        return new MeetingPage(Long.toString(roundId), root.getTrangThai(), root.getTietUuTienDau(),
                root.getTietUuTienCuoi(), stats.progress(),
                actor.permissions().schedule() && editable(root) && stats.soLopDangXepLich() == 0
                        && stats.tongSoLop() > 0,
                stats, page.rows().stream().map(r -> r.dto(root.getTietUuTienDau(), root.getTietUuTienCuoi()))
                        .toList(),
                query.page(), query.size(), page.total());
    }

    private static boolean editable(DotSinhHoat root) {
        return Set.of("NHAP", "BI_TRA_LAI").contains(root.getTrangThai()) && root.getNgayPhatHanh() == null;
    }

    private void writable(DotSinhHoat root) {
        if (!editable(root))
            throw new LichHopFailure(409, "STATE_CONFLICT");
        if (repo.statistics(root.getId(), root.getTietUuTienDau(), root.getTietUuTienCuoi())
                .soLopDangXepLich() > 0)
            throw new LichHopFailure(409, "SHCN_DANG_XEP_LICH");
    }

    private PeriodSlot priority(DotSinhHoat root) {
        var p = new PeriodSlot(root.getTietUuTienDau(), root.getTietUuTienCuoi());
        if (!settings.isWithinSession(p) || p.lastPeriod() > 14)
            throw invalid("tietUuTienCuoi");
        return p;
    }

    public AcceptedRun start(Actor actor, long roundId, Start command) {
        return begin(actor, roundId,
                "XEP_LAI_TOAN_BO".equals(command.mode()) ? r -> true : r -> "CHUA_XEP_LICH".equals(r.state()),
                null, null, false);
    }

    public AcceptedRun retry(Actor actor, long roundId, Retry command) {
        return begin(actor, roundId, r -> Set.of("CHUA_XEP_LICH", "LOI_XEP_LICH").contains(r.state()),
                command.from(), command.until(), true);
    }

    private long currentSource(long roundId) {
        long source = reference.sourceId();
        if (dots.audienceChanged(roundId, source))
            throw new LichHopFailure(409, "SHCN_PHAM_VI_LOP_DA_THAY_DOI");
        return source;
    }

    private AcceptedRun begin(Actor actor, long roundId, Predicate<Row> selector, LocalDate from,
            LocalDate until, boolean retry) {
        repo.globalLock(settings.getLockTimeoutMs());
        var root = dots.find(roundId, true);
        writable(root);
        priority(root);
        var selected = repo.rows(roundId, currentSource(roundId)).stream().filter(selector).toList();
        if (selected.isEmpty())
            throw new LichHopFailure(409, "SHCN_KHONG_CO_LOP_LOI");
        for (var row : selected) {
            if (from != null && from.isAfter(row.from()))
                throw invalid("tuNgayNoiRong");
            if (until != null && until.isBefore(row.until()))
                throw invalid("denNgayNoiRong");
        }
        var first = selected.stream().map(r -> from == null ? r.from() : from).min(Comparator.naturalOrder())
                .orElseThrow();
        var last = selected.stream().map(r -> until == null ? r.until() : until).max(Comparator.naturalOrder())
                .orElseThrow();
        teachers.loadBusySlots(root.getMaHocKy(),
                selected.stream().map(Row::teacher).collect(Collectors.toSet()), first, last);
        permissions.requireSchedule(actor.identity().userId());
        for (var row : selected)
            release(row);
        String request = UUID.randomUUID().toString();
        repo.begin(roundId, selected.stream().map(Row::id).toList(), request, OffsetDateTime.now(clock));
        repo.audit(actor.identity().userId(), retry ? "SHCN_LICH_HOP_RETRY_FAILED" : "SHCN_LICH_HOP_AUTO_START",
                roundId, request);
        var job = new Job(roundId, request, actor.identity().userId(), actor.identity().principal(), from,
                until);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    dispatch.accept(job);
                } catch (RuntimeException e) {
                    try {
                        fail(job, "Không thể đưa yêu cầu vào hàng đợi xếp lịch. Hãy chạy lại các lớp lỗi.");
                    } catch (RuntimeException cleanup) {
                        LOG.warn(
                                "SHCN accepted request {} awaits watchdog recovery after queue/cleanup failure",
                                job.request());
                    }
                }
            }
        });
        return new AcceptedRun(request, "DANG_XEP_LICH", selected.size());
    }

    private void checkDate(LocalDate date, PeriodSlot periods) {
        if (date == null || settings.getExcludeDaysOfWeek().contains(date.getDayOfWeek()))
            throw invalid("ngayHop");
        if (periods.lastPeriod() > 14 || !settings.isWithinSession(periods))
            throw invalid("tietCuoi");
        if (teachers.loadHolidayDates(date, date).contains(date))
            throw invalid("ngayHop");
    }

    private List<Conflict> conflicts(DotSinhHoat root, Row row, LocalDate date, PeriodSlot periods) {
        return teachers.loadBusySlots(root.getMaHocKy(), Set.of(row.teacher()), date, date).stream()
                .filter(s -> s.teacherCode().equals(row.teacher()) && s.date().equals(date)
                        && !Objects.equals(s.meetingId(), row.id()) && s.periods().overlaps(periods))
                .map(s -> new Conflict(s.date(), s.periods().firstPeriod(), s.periods().lastPeriod(),
                        s.meetingId() == null ? null : s.meetingId().toString()))
                .toList();
    }

    public Availability available(long roundId, Lookup input) {
        var root = dots.find(roundId, false);
        var periods = new PeriodSlot(input.first(), input.last());
        checkDate(input.date(), periods);
        long source = reference.sourceId();
        Row teacher = input.meetingId() == null ? null : repo.row(roundId, input.meetingId(), source);
        if (input.excludeId() != null)
            repo.row(roundId, input.excludeId(), source);
        Long exclusion = input.excludeId() == null ? input.meetingId() : input.excludeId();
        boolean free = teacher == null || conflicts(root, teacher, input.date(), periods).isEmpty();
        return new Availability(free,
                free ? null : "GVCN trùng lịch giảng dạy hoặc SHCN trong khoảng tiết đã chọn.",
                rooms.findAvailableRooms(input.date(), periods, exclusion).stream()
                        .map(r -> new RoomDTO(r.code(), r.building(), r.priorityGroup() + 1)).toList());
    }

    public MeetingDTO manual(Actor actor, long roundId, long meetingId, Manual command) {
        repo.globalLock(settings.getLockTimeoutMs());
        var root = dots.find(roundId, true);
        writable(root);
        long source = currentSource(roundId);
        var row = repo.row(roundId, meetingId, source);
        if (!Arrays.equals(row.version(), command.expectedVersion()))
            throw new LichHopFailure(409, "VERSION_CONFLICT");
        if ("OFFLINE".equals(row.mode()) && command.room() == null
                || "ONLINE".equals(row.mode()) && command.room() != null)
            throw invalid("maPhong");
        var periods = new PeriodSlot(command.first(), command.last());
        checkDate(command.date(), periods);
        var conflicts = conflicts(root, row, command.date(), periods);
        if (!conflicts.isEmpty())
            throw LichHopFailure.teacherConflict(conflicts);
        if ("OFFLINE".equals(row.mode()) && rooms.findAvailableRooms(command.date(), periods, row.id()).stream()
                .noneMatch(r -> r.code().equals(command.room())))
            throw new LichHopFailure(409, "SHCN_PHONG_KHONG_KHA_DUNG");
        boolean unchanged = Objects.equals(row.date(), command.date())
                && Objects.equals(row.first(), command.first()) && Objects.equals(row.last(), command.last())
                && Objects.equals(row.room(), command.room());
        permissions.requireSchedule(actor.identity().userId());
        if (!unchanged)
            release(row);
        String reservation = unchanged ? row.reservation() : null;
        if ("OFFLINE".equals(row.mode()) && reservation == null)
            reservation = rooms.reserveRoom(roundId, meetingId, command.room(), command.date(), periods)
                    .reference();
        repo.manual(roundId, meetingId, command, reservation, OffsetDateTime.now(clock));
        repo.audit(actor.identity().userId(), "SHCN_LICH_HOP_MANUAL_UPDATE", roundId, null);
        return repo.row(roundId, meetingId, source).dto(root.getTietUuTienDau(), root.getTietUuTienCuoi());
    }

    private void release(Row row) {
        if (row.reservation() != null)
            rooms.releaseReservation(new RoomReservation(row.reservation(), row.roundId(), row.id(), row.room(),
                    row.date(), row.periods()));
    }

    /** Called only by the trusted async runner, never a controller route. One global-lock TX per job. */
    public void process(Job job) {
        independent.executeWithoutResult(status -> {
            var actor = access.identify(job.accepted(), true);
            if (actor.userId() != job.actorId())
                throw LichHopFailure
                        .authorization(pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.deny(
                                pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
            permissions.requireSchedule(actor.userId());
            repo.globalLock(settings.getLockTimeoutMs());
            var root = dots.find(job.roundId(), true);
            if (!editable(root))
                throw new LichHopFailure(409, "STATE_CONFLICT");
            var priority = priority(root);
            var all = repo.rows(job.roundId(), currentSource(job.roundId()));
            var selected = all.stream()
                    .filter(r -> "DANG_XEP_LICH".equals(r.state()) && job.request().equals(r.request()))
                    .toList();
            if (selected.isEmpty())
                return;
            var candidates = selected.stream().map(r -> r.candidate(job.from(), job.until())).toList();
            var from = candidates.stream().map(LichHopSchedulerEngine.Meeting::from)
                    .min(Comparator.naturalOrder()).orElseThrow();
            var until = candidates.stream().map(LichHopSchedulerEngine.Meeting::until)
                    .max(Comparator.naturalOrder()).orElseThrow();
            var busy = teachers.loadBusySlots(root.getMaHocKy(), candidates.stream()
                    .map(LichHopSchedulerEngine.Meeting::teacherCode).collect(Collectors.toSet()), from, until);
            var holidays = teachers.loadHolidayDates(from, until);
            boolean offline = selected.stream().anyMatch(r -> "OFFLINE".equals(r.mode()));
            var allocations = engine.schedule(priority, candidates,
                    all.stream().collect(Collectors.groupingBy(Row::teacher, Collectors.counting())), busy,
                    offline ? rooms.loadActiveRooms() : List.of(),
                    offline ? rooms.loadRoomBusyAndLockSlots(from, until) : List.of(), holidays);
            permissions.requireSchedule(actor.userId());
            for (var allocation : allocations) {
                String reservation = null;
                if (allocation.roomCode() != null)
                    reservation = rooms.reserveRoom(job.roundId(), allocation.meetingId(),
                            allocation.roomCode(), allocation.date(), allocation.periods()).reference();
                repo.complete(job.roundId(), allocation, reservation, job.request(), OffsetDateTime.now(clock));
            }
            permissions.requireSchedule(actor.userId());
            repo.audit(job.actorId(), "SHCN_LICH_HOP_AUTO_COMPLETED", job.roundId(), job.request());
        });
    }

    public void fail(Job job, String reason) {
        independent.executeWithoutResult(status -> {
            repo.globalLock(settings.getLockTimeoutMs());
            dots.find(job.roundId(), true);
            if (repo.failRequest(job.roundId(), job.request(), reason, OffsetDateTime.now(clock)) > 0)
                repo.audit(job.actorId(), "SHCN_LICH_HOP_AUTO_COMPLETED", job.roundId(), job.request());
        });
    }

    public void recoverStale() {
        independent.executeWithoutResult(status -> {
            repo.globalLock(0);
            for (var pending : repo.staleRequests(OffsetDateTime.now(clock).minusMinutes(5))) {
                dots.find(pending.roundId(), true);
                if (repo.failRequest(pending.roundId(), pending.request(),
                        "Quá thời gian xếp lịch 5 phút hoặc tiến trình bị gián đoạn. Hãy chạy lại các lớp lỗi.",
                        OffsetDateTime.now(clock)) > 0)
                    repo.audit(null, "SHCN_LICH_HOP_AUTO_COMPLETED", pending.roundId(), pending.request());
            }
        });
    }
}
