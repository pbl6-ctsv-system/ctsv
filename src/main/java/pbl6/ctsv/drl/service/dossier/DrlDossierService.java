package pbl6.ctsv.drl.service.dossier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Collection;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Meta;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceChange;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Meeting;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.MeetingPatch;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.AttendanceItem;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.AttendanceSummary;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.Document;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.DossierDetail;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.Generation;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.MeetingDetail;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.Participants;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.Readiness;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.Slot;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.Ballot;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.State;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

/** Class dossier orchestration. All rendering and storage I/O happen between short business transactions. */
public final class DrlDossierService {
    public static final String FILE_SCOPE = "module:drl";
    private final DrlClassRepository classes;
    private final DrlDossierRepository store;
    private final DrlFormRepository forms;
    private final TransactionTemplate tx;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;
    private final StaffReferenceSource staff;
    private final DrlReferenceData sources;
    private final ObjectProvider<ManagedFiles> files;
    private final ObjectProvider<ManagedDocuments> documents;
    private final DrlDossierPdfRenderer renderer;

    public DrlDossierService(DrlClassRepository classes, DrlDossierRepository store, DrlFormRepository forms,
                             PlatformTransactionManager manager, FoundationAuthzPort authz,
                             StudentReferenceSource students, StaffReferenceSource staff, DrlReferenceData sources,
                             ObjectProvider<ManagedFiles> files, ObjectProvider<ManagedDocuments> documents,
                             DrlDossierPdfRenderer renderer) {
        this.classes = classes;
        this.store = store;
        this.forms = forms;
        this.tx = new TransactionTemplate(manager);
        this.authz = authz;
        this.students = students;
        this.staff = staff;
        this.sources = sources;
        this.files = files;
        this.documents = documents;
        this.renderer = renderer;
    }

    public MeetingDetail meeting(UserIdentity actor, long id) {
        Classroom initial = readable(actor, id);
        return tx.execute(status -> {
            classes.lockClass(initial, false);
            Classroom row = readable(actor, id);
            var state = store.state(id);
            var meeting = store.meeting(id);
            var leader = row.leaderId() == null ? null : students.studentIdentities(Set.of(row.leaderId())).get(row.leaderId());
            var advisor = row.advisorId() == null ? null : staff.staffIdentities(Set.of(row.advisorId())).get(row.advisorId());
            var result = new MeetingDetail(DrlWire.id(id), DrlWire.wire(row.classLockedAt()), DrlWire.wire(state.createdAt()),
                    DrlWire.wire(classes.serverTime()), new DrlDossierResponse.Meeting(DrlWire.wire(meeting.startedAt()),
                    DrlWire.wire(meeting.endedAt()), meeting.location(), meeting.content(), meeting.recommendations()),
                    new Participants(leader == null ? null : leader.fullName(), advisor == null ? null : advisor.fullName()),
                    summary(store.ballots(id)), canUpdate(actor, row, state) ? List.of("update") : List.of());
            requireRead(actor, row);
            return result;
        });
    }

    public void saveMeeting(UserIdentity actor, long id, Supplier<MeetingPatch> payload) {
        Classroom initial = writable(actor, id, false);
        MeetingPatch patch = payload.get();
        write(() -> {
            classes.lockClass(initial, true);
            Classroom row = writable(actor, id, false);
            var old = store.meeting(id);
            store.saveMeeting(id, old, patch.merge(old), actor.userId());
            requireManage(actor, row);
            return null;
        });
    }

    public Collection<AttendanceItem> attendance(UserIdentity actor, long id, String keyword, String filter, int page, int size) {
        Classroom initial = readable(actor, id);
        return tx.execute(status -> {
            classes.lockClass(initial, false);
            Classroom row = readable(actor, id);
            var ballots = store.ballots(id);
            var identities = ballots.isEmpty() ? Map.<Long, StudentReferenceSource.StudentIdentity>of()
                    : students.studentIdentities(ballots.stream().map(Ballot::studentId).collect(Collectors.toSet()));
            List<String> actions = canUpdate(actor, row, store.state(id)) ? List.of("update") : List.of();
            String search = DrlWire.fold(keyword);
            var items = ballots.stream().map(ballot -> {
                var student = identities.get(ballot.studentId());
                return new AttendanceItem(DrlWire.id(ballot.id()), DrlWire.id(ballot.studentId()),
                        student == null ? null : student.mssv(), student == null ? null : student.fullName(),
                        ballot.attendance(), actions);
            }).filter(item -> filter.equals("ALL") || (filter.equals("UNMARKED") ? item.attendanceStatus() == null
                    : item.attendanceStatus() != null && filter.equals(item.attendanceStatus().name())))
                    .filter(item -> keyword == null || DrlWire.fold(item.studentCode()).contains(search)
                            || DrlWire.fold(item.studentName()).contains(search))
                    .sorted(Comparator.comparing(AttendanceItem::studentCode, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparingLong(item -> Long.parseLong(item.ballotId()))).toList();
            long offset = (long) page * size;
            List<AttendanceItem> selected = offset >= items.size() ? List.of()
                    : items.subList((int) offset, (int) Math.min(items.size(), offset + size));
            requireRead(actor, row);
            return new Collection<>(selected, DrlPaging.of(page, size, items.size()), actions, new Meta("DRL", "LOP"));
        });
    }

    public void saveAttendance(UserIdentity actor, long id, Supplier<List<AttendanceChange>> payload) {
        Classroom initial = writable(actor, id, false);
        List<AttendanceChange> changes = payload.get();
        // Object concealment takes precedence over attempting any partial write.
        requireBallots(changes, store.ballots(id));
        write(() -> {
            classes.lockClass(initial, true);
            Classroom row = writable(actor, id, false);
            var old = requireBallots(changes, store.ballots(id));
            store.saveAttendance(id, changes, old, actor.userId());
            requireManage(actor, row);
            return null;
        });
    }

    public DossierDetail dossier(UserIdentity actor, long id) {
        Classroom initial = readable(actor, id);
        return tx.execute(status -> {
            classes.lockClass(initial, false);
            Classroom row = readable(actor, id);
            var result = detail(actor, row, store.state(id));
            requireRead(actor, row);
            return result;
        });
    }

    private record Preparation(DrlDossierSnapshot.Data snapshot, DossierDetail existing, UUID generation,
                               UUID minutesOperation, UUID summaryOperation) {}
    private record Candidate(DrlDossierPdfRenderer.Document pdf, ManagedFiles.Info file) {}

    public Generation generate(UserIdentity actor, long id, Runnable payload) {
        Classroom initial = writable(actor, id, true);
        payload.run();
        if (store.state(id).createdAt() != null) {
            return write(() -> {
                classes.lockClass(initial, true);
                var row = writable(actor, id, true);
                var existing = detail(actor, row, store.state(id));
                requireManage(actor, row);
                return new Generation(existing, false);
            });
        }
        try {
            ManagedFiles storage = requiredFiles();
            ManagedDocuments metadata = requiredDocuments();
            var fonts = renderer.loadFonts();
            Preparation preparation = write(() -> {
                sources.openSnapshot();
                classes.lockClass(initial, true);
                Classroom row = writable(actor, id, true);
                var state = store.state(id);
                if (state.createdAt() != null) {
                    var existing = detail(actor, row, state);
                    requireManage(actor, row);
                    return new Preparation(null, existing, null, null, null);
                }
                var meeting = store.meeting(id);
                var ballots = store.ballots(id);
                requireReady(row, meeting, ballots);
                var snapshot = DrlDossierSnapshot.load(row, state, meeting, ballots, forms.load(row.formVersionId()),
                        students, staff, actor.userId(), fonts.descriptor());
                UUID generation = UUID.randomUUID();
                UUID minutes = UUID.randomUUID();
                UUID summary = UUID.randomUUID();
                store.prepare(id, actor.userId(), generation, minutes, summary, snapshot.hash(), DrlDossierPdfRenderer.VERSION);
                requireManage(actor, row);
                return new Preparation(snapshot, null, generation, minutes, summary);
            });
            if (preparation.existing() != null) {
                return new Generation(preparation.existing(), false);
            }
            var rendered = renderer.render(preparation.snapshot().input(), fonts);
            var candidates = new ArrayList<Candidate>();
            for (var pdf : rendered.documents()) {
                UUID operation = pdf.type().equals("BIEN_BAN") ? preparation.minutesOperation() : preparation.summaryOperation();
                var stored = storage.store(FILE_SCOPE, operation, actor.userId(), pdf.bytes(),
                        "drl-" + id + "-" + pdf.type().toLowerCase(java.util.Locale.ROOT) + ".pdf");
                candidates.add(new Candidate(pdf, stored));
            }
            return write(() -> {
                sources.openSnapshot();
                classes.lockClass(initial, true);
                Classroom row = writable(actor, id, true);
                var state = store.state(id);
                if (state.createdAt() != null) {
                    var existing = detail(actor, row, state);
                    requireManage(actor, row);
                    return new Generation(existing, false);
                }
                var meeting = store.meeting(id);
                var ballots = store.ballots(id);
                requireReady(row, meeting, ballots);
                var current = DrlDossierSnapshot.load(row, state, meeting, ballots, forms.load(row.formVersionId()),
                        students, staff, actor.userId(), fonts.descriptor());
                if (!current.hash().equals(preparation.snapshot().hash())) {
                    throw conflict("request", "SNAPSHOT_CHANGED");
                }
                var originals = candidates.stream().map(candidate -> original(row, current, candidate)).toList();
                var created = metadata.createPrepared("DRL", FILE_SCOPE, DrlDossierRepository.SIGNING_ADAPTER,
                        "DRL:CLASS_ROUND:" + id, current.hash(), actor.userId(), classes.serverTime(), originals);
                var links = created.stream().map(document -> new DrlDossierRepository.Link(
                        document.type().equals("BIEN_BAN") ? 1 : 2, document.versionId(), DrlDossierPdfRenderer.VERSION)).toList();
                requireManage(actor, row);
                store.complete(id, actor.userId(), preparation.generation(), links, classes.serverTime());
                var completed = detail(actor, row, store.state(id));
                requireManage(actor, row);
                return new Generation(completed, true);
            });
        } catch (FileProblem failure) {
            if (failure.status() == 413) {
                throw DrlProblem.unprocessable("DRL_DOSSIER_PDF_LIMIT_EXCEEDED", "PDF quá lớn",
                        "Nội dung hồ sơ vượt giới hạn tệp PDF.");
            }
            throw DrlProblem.publicFailure(failure.status(), failure.getMessage());
        } catch (ManagedDocuments.Problem failure) {
            throw failure.status() == 409 ? conflict("request", "SNAPSHOT_CHANGED")
                    : DrlProblem.publicFailure(failure.status(), failure.code());
        } catch (DrlDossierPdfRenderer.Failure failure) {
            throw DrlProblem.publicFailure(failure.status(), failure.errorCode());
        }
    }

    private ManagedDocuments.Original original(Classroom row, DrlDossierSnapshot.Data snapshot, Candidate candidate) {
        var pdf = candidate.pdf();
        if (!candidate.file().ready() || !Objects.equals(pdf.sha256(), candidate.file().sha256())) {
            throw DrlProblem.publicFailure(502, "FILE_INTEGRITY_FAILED");
        }
        var slots = new ArrayList<ManagedDocuments.SlotInput>();
        int position = 1;
        for (var slot : pdf.slots()) {
            var recipient = snapshot.recipients().stream().filter(value -> value.role().equals(slot.role())).findFirst().orElseThrow();
            slots.add(new ManagedDocuments.SlotInput(position++, slot.role(), recipient.userId(), recipient.staffId(),
                    slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
        }
        String title = (pdf.type().equals("BIEN_BAN") ? "Biên bản họp lớp" : "Bảng tổng hợp kết quả ĐRL")
                + " - " + snapshot.input().classCode() + " - " + row.roundCode();
        return new ManagedDocuments.Original(pdf.type(), title, row.facultyId(), candidate.file().id(), pdf.sha256(), slots);
    }

    private DossierDetail detail(UserIdentity actor, Classroom row, State state) {
        if (state.createdAt() == null) {
            var ready = readiness(row, store.meeting(row.classRoundId()), store.ballots(row.classRoundId()));
            return new DossierDetail(DrlWire.id(row.classRoundId()), DrlWire.wire(row.classLockedAt()), null,
                    DrlWire.wire(classes.serverTime()), ready, null, List.of(),
                    canManage(actor, row) && row.status() == RoundStatus.OPEN && ready.blockingReasons().isEmpty()
                            ? List.of("generateDossier") : List.of());
        }
        var links = store.links(row.classRoundId());
        if (links.size() != 2 || !links.stream().map(DrlDossierRepository.Link::type).collect(Collectors.toSet()).equals(Set.of(1, 2))
                || links.stream().map(DrlDossierRepository.Link::versionId).distinct().count() != 2) {
            throw conflict("request", "SOURCE_DATA_INCOMPLETE");
        }
        var documents = requiredDocuments();
        var described = publicDependency(() -> documents.describe("DRL",
                links.stream().map(DrlDossierRepository.Link::versionId).toList()));
        if (described.size() != 2 || described.stream().map(ManagedDocuments.Document::versionId).distinct().count() != 2) {
            throw conflict("request", "SOURCE_DATA_INCOMPLETE");
        }
        var metadata = described.stream().collect(Collectors.toMap(ManagedDocuments.Document::versionId,
                value -> publicDependency(() -> store.current(documents, value))));
        var result = new ArrayList<Document>();
        String hash = null;
        for (var link : links) {
            var document = metadata.get(link.versionId());
            String expectedType = link.type() == 1 ? "BIEN_BAN" : "BANG_TONG_HOP";
            if (document == null || !expectedType.equals(document.type())
                    || !validHash(document.snapshotSha256()) || !validHash(document.sha256())) {
                throw conflict("request", "SOURCE_DATA_INCOMPLETE");
            }
            String snapshotHash = document.snapshotSha256().toLowerCase(java.util.Locale.ROOT);
            if (hash != null && !hash.equals(snapshotHash)) {
                throw conflict("request", "SOURCE_DATA_INCOMPLETE");
            }
            hash = snapshotHash;
            var scoped = publicDependency(() -> requiredFiles().describeScoped(document.fileId()));
            List<String> actions = canRead(actor, row) && scoped.file().ready() && FILE_SCOPE.equals(scoped.scope())
                    && Objects.equals(scoped.file().sha256(), document.sha256())
                    ? List.of("viewAttachment", "downloadPdf") : List.of();
            result.add(new Document(DrlWire.id(document.documentId()), DrlWire.id(document.versionId()), document.type(),
                    document.title(), link.layoutVersion(), new DrlDossierResponse.File(DrlWire.id(document.fileId()),
                    document.fileName(), "application/pdf", Long.toString(document.size()), document.sha256(),
                    document.pageCount(), actions), document.slots().stream().map(slot -> new Slot(DrlWire.id(slot.id()),
                    slot.role(), slot.page(), slot.x(), slot.y(), slot.width(), slot.height(),
                    switch (slot.state()) {
                        case "prepared" -> "PREPARED";
                        case "signed" -> "SIGNED";
                        case "IN_PROGRESS", "PENDING_SAVE", "PENDING_RECONCILIATION" -> slot.state();
                        case null, default -> null;
                    }, List.of())).toList(), actions));
        }
        return new DossierDetail(DrlWire.id(row.classRoundId()), DrlWire.wire(row.classLockedAt()), DrlWire.wire(state.createdAt()),
                DrlWire.wire(classes.serverTime()), null, hash, List.copyOf(result), List.of());
    }

    private <T> T write(Supplier<T> operation) {
        try {
            return tx.execute(status -> operation.get());
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private static <T> T publicDependency(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ManagedDocuments.Problem failure) {
            throw failure.status() == 409 ? conflict("request", "SOURCE_DATA_INCOMPLETE")
                    : DrlProblem.publicFailure(failure.status(), failure.code());
        } catch (FileProblem failure) {
            throw failure.status() == 404 ? conflict("request", "SOURCE_DATA_INCOMPLETE")
                    : DrlProblem.publicFailure(failure.status(), failure.getMessage());
        }
    }

    private Classroom readable(UserIdentity actor, long id) {
        var row = scope(actor, id);
        requireRead(actor, row);
        requireTime(row);
        return row;
    }

    private Classroom writable(UserIdentity actor, long id, boolean generate) {
        var row = scope(actor, id);
        requireManage(actor, row);
        if (row.status() == RoundStatus.PUBLISHED) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt đã công bố và chỉ được xem.");
        }
        requireTime(row);
        if (!generate && store.state(id).createdAt() != null) {
            throw conflict("request", "DOSSIER_LOCKED");
        }
        return row;
    }

    private Classroom scope(UserIdentity actor, long id) {
        var row = classes.find(id).orElseThrow(DrlProblem::notFound);
        if (row.status() == RoundStatus.DRAFT || (!leader(actor, row)
                && !(actor.staffId() != null && actor.staffId().equals(row.advisorId())))) {
            throw DrlProblem.notFound();
        }
        return row;
    }

    private void requireRead(UserIdentity actor, Classroom row) {
        var leader = leader(actor, row) ? authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read") : null;
        var advisor = actor.staffId() != null && actor.staffId().equals(row.advisorId())
                ? authz.checkDynamic(GVCN, DRL, "drl.class.read") : null;
        if (!allowed(leader) && !allowed(advisor)) {
            throw DrlProblem.forbidden(leader != null ? leader : advisor != null ? advisor : denied());
        }
    }

    private boolean canRead(UserIdentity actor, Classroom row) {
        return (leader(actor, row) && allowed(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")))
                || (actor.staffId() != null && actor.staffId().equals(row.advisorId())
                && allowed(authz.checkDynamic(GVCN, DRL, "drl.class.read")));
    }

    private static boolean validHash(String hash) {
        return hash != null && hash.matches("[a-fA-F0-9]{64}");
    }

    private boolean canManage(UserIdentity actor, Classroom row) {
        return leader(actor, row) && allowed(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.manage"));
    }

    private void requireManage(UserIdentity actor, Classroom row) {
        var decision = leader(actor, row) ? authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.manage") : denied();
        if (!allowed(decision)) {
            throw DrlProblem.forbidden(decision == null ? denied() : decision);
        }
    }

    private boolean canUpdate(UserIdentity actor, Classroom row, State state) {
        return row.status() == RoundStatus.OPEN && state.createdAt() == null && canManage(actor, row);
    }

    private void requireTime(Classroom row) {
        if (classes.serverTime().isBefore(row.classStartAt())) {
            throw DrlProblem.forbiddenState("ACTION_FORBIDDEN_IN_STATE", "Chưa đến thời gian làm việc cấp lớp.");
        }
    }

    private static boolean leader(UserIdentity actor, Classroom row) {
        return actor != null && actor.studentId() != null && actor.studentId().equals(row.leaderId());
    }

    private static boolean allowed(AuthorizationDecision decision) {
        return decision != null && decision.allowed();
    }

    private static AuthorizationDecision denied() {
        return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
    }

    private static Map<Long, Ballot> requireBallots(List<AttendanceChange> changes, List<Ballot> ballots) {
        var rows = ballots.stream().collect(Collectors.toMap(Ballot::id, value -> value));
        if (changes.stream().anyMatch(change -> !rows.containsKey(change.ballotId()))) {
            throw DrlProblem.notFound();
        }
        return rows;
    }

    private static AttendanceSummary summary(List<Ballot> rows) {
        return new AttendanceSummary(rows.size(), count(rows, AttendanceStatus.PRESENT),
                count(rows, AttendanceStatus.EXCUSED_ABSENCE), count(rows, AttendanceStatus.UNEXCUSED_ABSENCE), count(rows, null));
    }

    private static long count(List<Ballot> rows, AttendanceStatus status) {
        return rows.stream().filter(row -> row.attendance() == status).count();
    }

    private static Readiness readiness(Classroom row, Meeting meeting, List<Ballot> rows) {
        var blockers = new ArrayList<String>();
        if (row.classLockedAt() == null) {
            blockers.add("CLASS_NOT_LOCKED");
        }
        var missing = meeting.missingFields();
        if (!missing.isEmpty()) {
            blockers.add("MEETING_INCOMPLETE");
        }
        long unmarked = count(rows, null);
        if (unmarked > 0) {
            blockers.add("ATTENDANCE_INCOMPLETE");
        }
        return new Readiness(List.copyOf(blockers), missing, unmarked);
    }

    private static void requireReady(Classroom row, Meeting meeting, List<Ballot> rows) {
        if (row.classLockedAt() == null) {
            throw conflict("classLockedAt", "CLASS_NOT_LOCKED");
        }
        if (!meeting.missingFields().isEmpty()) {
            throw conflict(meeting.missingFields().getFirst(), "MEETING_INCOMPLETE");
        }
        if (count(rows, null) > 0) {
            throw conflict("attendance", "ATTENDANCE_INCOMPLETE");
        }
    }

    static DrlProblem conflict(String field, String code) {
        return DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Hồ sơ chưa thể thực hiện",
                "Hãy đọc lại dữ liệu và hoàn thiện điều kiện lập hồ sơ.",
                List.of(new DrlProblem.ErrorLocation(field.equals("request") ? "REQUEST" : "FIELD", field, code,
                        "Dữ liệu hồ sơ đã thay đổi hoặc chưa đầy đủ.")));
    }

    private ManagedFiles requiredFiles() {
        var value = files.getIfAvailable();
        if (value == null) {
            throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        return value;
    }

    private ManagedDocuments requiredDocuments() {
        var value = documents.getIfAvailable();
        if (value == null) {
            throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        return value;
    }
}
