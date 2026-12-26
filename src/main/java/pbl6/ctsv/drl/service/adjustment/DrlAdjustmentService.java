package pbl6.ctsv.drl.service.adjustment;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository.Candidate;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.adjustment.DrlAdjustmentResponse.*;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse.ClassItem;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository.Change;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository.ScoreRow;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.drl.service.adjustment.DrlAdjustmentRules.conflict;
import static pbl6.ctsv.drl.service.dossier.DrlDossierService.FILE_SCOPE;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

public final class DrlAdjustmentService {
    public record Target(long round, long root, long ballot) {}
    public record Command(String officeTotal, String reason, long supportingFileId, boolean correction, UUID key) {}
    public record PdfInput(String name, byte[] bytes) {}
    private record Access(Classroom classroom, boolean writable) {}
    private final DrlAdjustmentRepository store;
    private final DrlReviewRepository reviews;
    private final DrlClassRepository classes;
    private final DrlFormRepository forms;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;
    private final ManagedFiles files;
    private final TransactionTemplate tx;

    public DrlAdjustmentService(DrlAdjustmentRepository store, DrlReviewRepository reviews, DrlClassRepository classes,
            DrlFormRepository forms, FoundationAuthzPort authz, StudentReferenceSource students,
            ManagedFiles files, PlatformTransactionManager manager) {
        this.store = store;
        this.reviews = reviews;
        this.classes = classes;
        this.forms = forms;
        this.authz = authz;
        this.students = students;
        this.files = files;
        this.tx = new TransactionTemplate(manager);
    }

    private enum Grant { ADJUST, REVIEW, APPROVE }

    public void requirePermission(long actor, boolean adjustOnly) {
        grant(actor, adjustOnly);
    }

    public boolean requireLookupPermission(long actor) {
        var adjust = authz.checkManagement(actor, DRL, "drl.record.adjust");
        if (adjust != null && adjust.allowed()) return true;
        var approve = authz.checkManagement(actor, DRL, "drl.round.approve");
        if (approve != null && approve.allowed()) return false;
        throw DrlAccess.denied(adjust, approve);
    }

    private Grant grant(long actor, boolean adjustOnly) {
        var decision = authz.checkManagement(actor, DRL, "drl.record.adjust");
        if (decision != null && decision.allowed()) {
            return Grant.ADJUST;
        }
        if (adjustOnly) {
            throw DrlAccess.denied(decision);
        }
        var review = authz.checkManagement(actor, DRL, "drl.record.review");
        if (review != null && review.allowed()) {
            return Grant.REVIEW;
        }
        var approval = authz.checkManagement(actor, DRL, "drl.round.approve");
        if (approval != null && approval.allowed()) {
            return Grant.APPROVE;
        }
        throw DrlAccess.denied(decision, review, approval);
    }

    private Access lock(long actor, long round, long root, Long ballot, boolean write) {
        requirePermission(actor, write);
        var initial = classes.find(root).filter(row -> row.roundId() == round).orElseThrow(DrlProblem::notFound);
        classes.lockClass(initial, false);
        if (ballot != null) {
            classes.lockBallot(root, ballot, write);
        }
        var grant = grant(actor, write);
        var row = classes.find(root).filter(value -> value.roundId() == round && value.classLockedAt() != null)
                .orElseThrow(DrlProblem::notFound);
        reviews.require(round, root);
        return new Access(row, grant == Grant.ADJUST && row.status() == RoundStatus.OPEN);
    }

    public Collection<ClassItem> list(long actor, long round, int page, int size) {
        return tx.execute(status -> {
            requirePermission(actor, true);
            long count = reviews.count(round);
            var rows = reviews.page(round, page, size);
            var names = students.classIdentities(rows.stream().map(DrlReviewRepository.Row::classId).collect(Collectors.toSet()));
            var items = rows.stream().map(row -> {
                var name = names.get(row.classId());
                if (name == null) {
                    throw conflict();
                }
                return new ClassItem(DrlWire.id(round), DrlWire.id(row.id()), name.code(), name.name(), row.signedAt(),
                        null, null, List.of());
            }).toList();
            return new Collection<>(items, DrlPaging.of(page, size, count), round);
        });
    }

    public record Filter(String keyword, Long faculty, Long root, Boolean adjusted) {
        boolean includes(Candidate row) {
            return (faculty == null || faculty == row.facultyRound()) && (root == null || root == row.root())
                    && (adjusted == null || adjusted == row.adjusted());
        }
    }

    public Lookup lookup(long actor, long round, Filter filter, int page, int size) {
        return tx.execute(status -> {
            boolean writable = requireLookupPermission(actor);
            var scope = store.lookupScope(round);
            var all = store.candidates(round);
            if (!writable && all.isEmpty()) {
                var read = authz.checkManagement(actor, DRL, "drl.round.read");
                if (read == null || !read.allowed()) throw DrlProblem.notFound();
            }
            var scopes = new LinkedHashMap<Long, Candidate>();
            for (var row : all) scopes.putIfAbsent(row.root(), row);
            var options = lookupClasses(List.copyOf(scopes.values()));
            String term = DrlWire.fold(filter.keyword());
            var identities = term.isEmpty() ? Map.<Long, StudentIdentity>of() : names(all);
            var matches = new ArrayList<Candidate>();
            var partial = new ArrayList<Candidate>();
            for (var row : all) {
                if (term.isEmpty()) {
                    if (filter.includes(row)) matches.add(row);
                    continue;
                }
                var person = identities.get(row.student());
                if (person == null) throw conflict();
                String code = DrlWire.fold(person.mssv());
                if (code.equals(term)) matches.add(row);
                else if (code.contains(term) || DrlWire.fold(person.fullName()).contains(term)) partial.add(row);
            }
            matches.addAll(partial);
            var slice = matches.stream().skip((long) page * size).limit(size).toList();
            var people = term.isEmpty() ? names(slice) : identities;
            var scores = store.pageScores(round, slice.stream().map(Candidate::ballot).toList(), scope.published());
            var items = slice.stream().map(row -> {
                var value = scores.get(row.ballot());
                if (value == null || value.student() != row.student() || (value.office() != null) != row.adjusted())
                    throw conflict();
                return score(row.root(), writable && !scope.published(), value, people.get(row.student()));
            }).toList();
            var meta = new LookupMeta("DRL", "QUAN_LY", DrlWire.id(round), scope.maximum(), scope.published(), all.size(),
                    all.stream().filter(Candidate::adjusted).count(), options);
            return new Lookup(items, DrlPaging.of(page, size, matches.size()), List.of(), meta);
        });
    }

    private Map<Long, StudentIdentity> names(List<Candidate> rows) {
        return rows.isEmpty() ? Map.of() : students.studentIdentities(
                rows.stream().map(Candidate::student).collect(Collectors.toSet()));
    }

    private List<LookupClass> lookupClasses(List<Candidate> rows) {
        if (rows.isEmpty()) return List.of();
        var labels = students.classIdentities(rows.stream().map(Candidate::classId).collect(Collectors.toSet()));
        var units = students.unitIdentities(rows.stream().map(Candidate::unit).collect(Collectors.toSet()));
        return rows.stream().map(row -> {
            var label = labels.get(row.classId());
            var unit = units.get(row.unit());
            if (label == null || unit == null) throw conflict();
            return new LookupClass(DrlWire.id(row.root()), label.code(), label.name(),
                    DrlWire.id(row.facultyRound()), unit.name());
        }).toList();
    }

    public Collection<Score> scores(long actor, long round, long root, int page, int size) {
        return tx.execute(status -> {
            var access = lock(actor, round, root, null, false);
            var rows = store.page(root, page, size);
            return new Collection<>(scores(access, rows), DrlPaging.of(page, size, store.count(root)), round);
        });
    }

    public Score detail(long actor, Target target) {
        return tx.execute(status -> {
            var access = lock(actor, target.round(), target.root(), target.ballot(), false);
            return scores(access, List.of(store.require(target.root(), target.ballot()))).getFirst();
        });
    }

    private List<Score> scores(Access access, List<ScoreRow> rows) {
        var names = students.studentIdentities(rows.stream().map(ScoreRow::student).collect(Collectors.toSet()));
        return rows.stream().map(row -> score(access.classroom().classRoundId(), access.writable(),
                row, names.get(row.student()))).toList();
    }

    private static Score score(long root, boolean writable, ScoreRow row, StudentIdentity student) {
        if (student == null) throw conflict();
        List<String> actions = List.of();
        if (writable && !row.published()) {
            actions = row.office() == null ? List.of("adjust", "uploadDocument")
                    : List.of("adjust", "uploadDocument", "correctAdjustment");
        }
        return new Score(DrlWire.id(row.ballot()), DrlWire.id(root), DrlWire.id(row.student()),
                student.mssv(), student.fullName(), row.locked(), row.locked(), row.source(), row.classRating(),
                row.office(), row.total(), row.rating(), row.published(), actions);
    }

    public Collection<Entry> history(long actor, Target target, int page, int size) {
        return tx.execute(status -> {
            lock(actor, target.round(), target.root(), target.ballot(), false);
            store.require(target.root(), target.ballot());
            return new Collection<>(store.history(target.ballot(), page, size),
                    DrlPaging.of(page, size, store.historyCount(target.ballot())), target.round());
        });
    }

    public Receipt save(long actor, Target target, Command command) {
        requirePermission(actor, true);
        String reason = normalizeReason(command.reason());
        try {
            return tx.execute(status -> {
                store.lockCommand(actor, command.key());
                var access = lock(actor, target.round(), target.root(), target.ballot(), true);
                var row = store.require(target.root(), target.ballot());
                long form = access.classroom().formVersionId();
                var scoring = new DrlScoring(forms.load(form));
                var next = DrlAdjustmentRules.result(scoring, row.locked(), command.officeTotal());
                var prior = store.receipt(actor, command.key());
                if (prior.isPresent() && !prior.get().entry().supportingFileId().equals(DrlWire.id(command.supportingFileId()))) {
                    throw DrlProblem.keyReused();
                }
                var file = storage().forBinding(FILE_SCOPE, command.supportingFileId());
                requirePermission(actor, true);
                String fingerprint = fingerprint(target, command, next.finalScore(), reason, file.file().sha256());
                if (prior.isPresent()) {
                    if (!fingerprint.equals(prior.get().fingerprint())) {
                        throw DrlProblem.keyReused();
                    }
                    return new Receipt(prior.get().entry(), true);
                }
                if (!access.writable()) {
                    throw conflict();
                }
                if (!file.file().ready() || (file.bound() ? !store.usedByClass(target.root(), command.supportingFileId())
                        : !Objects.equals(file.file().owner(), actor))) {
                    throw scopeConflict();
                }
                var latest = store.history(target.ballot(), 0, 1);
                var previous = latest.isEmpty() ? null : latest.getFirst();
                DrlAdjustmentRules.check(command.correction(), row.total(), next.finalScore(),
                        previous == null ? null : previous.reason(),
                        previous == null ? null : Long.valueOf(previous.supportingFileId()), reason, command.supportingFileId());
                var before = scoring.result(row.locked(), row.locked(), row.office());
                var change = new Change(target.ballot(), form, previous == null ? 1 : previous.adjustmentNumber() + 1,
                        row.total(), next.finalScore(), before.finalRating().minScore(), next.finalRating().minScore(),
                        reason, command.supportingFileId(), actor, command.key(), fingerprint, command.correction());
                var entry = store.append(target.round(), change);
                // The shared round revision can block even after the ballot and file are locked.
                requirePermission(actor, true);
                return new Receipt(entry, false);
            });
        } catch (FileProblem failure) {
            throw scopeConflict();
        } catch (DataAccessException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private static String normalizeReason(String value) {
        String reason = value == null ? "" : Normalizer.normalize(DrlWire.trimText(value), Normalizer.Form.NFC);
        if (reason.isBlank() || reason.length() > 2000) {
            throw DrlProblem.invalidField("reason", "Nhập lý do từ 1 đến 2.000 ký tự.");
        }
        return reason;
    }

    private static String fingerprint(Target target, Command command, String score, String reason, String hash) {
        String value = target.round() + "|" + target.root() + "|" + target.ballot() + "|" + command.correction()
                + "|" + score + "|" + command.supportingFileId() + "|" + hash + "|" + reason;
        return CaPdfPreflight.sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    public UploadReceipt upload(long actor, long round, long root, UUID key, Supplier<PdfInput> input) {
        requireUpload(actor, round, root);
        var pdf = input.get();
        try {
            var saved = storage().storeWithReceipt(FILE_SCOPE, key, actor, pdf.bytes(), pdf.name());
            var file = saved.file();
            requireUpload(actor, round, root);
            var result = new Upload(DrlWire.id(file.id()), file.name(), Long.toString(file.size()), file.sha256(),
                    "application/pdf");
            return new UploadReceipt(result, saved.replay());
        } catch (FileProblem failure) {
            if ("KEY_REUSED".equals(failure.getMessage())) {
                throw DrlProblem.keyReused();
            }
            throw DrlProblem.publicFailure(failure.status(), failure.getMessage());
        }
    }

    private void requireUpload(long actor, long round, long root) {
        tx.executeWithoutResult(status -> {
            if (!lock(actor, round, root, null, true).writable()) {
                throw conflict();
            }
        });
    }

    public ManagedFiles.Pdf download(long actor, Target target, long fileId) {
        requireFile(actor, target, fileId);
        try {
            var pdf = storage().read(fileId);
            requireFile(actor, target, fileId);
            return pdf;
        } catch (FileProblem failure) {
            throw DrlProblem.publicFailure(failure.status(), failure.getMessage());
        } catch (IllegalStateException failure) {
            throw scopeConflict();
        }
    }

    private void requireFile(long actor, Target target, long fileId) {
        tx.executeWithoutResult(status -> {
            lock(actor, target.round(), target.root(), target.ballot(), false);
            if (!store.linked(target.ballot(), fileId)) {
                throw DrlProblem.notFound();
            }
        });
    }

    private ManagedFiles storage() {
        if (files == null) {
            throw DrlProblem.publicFailure(503, "STORAGE_UNAVAILABLE");
        }
        return files;
    }

    private static DrlProblem scopeConflict() {
        return DrlProblem.conflict("DRL_SUPPORTING_DOCUMENT_SCOPE_CONFLICT", "Tờ trình không hợp lệ cho lớp này.");
    }
}
