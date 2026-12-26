package pbl6.ctsv.drl.service.review;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository.Row;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Document;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

public final class DrlRecordReviewService {
    private record Pair(Document minutes, Document summary) {}
    private final DrlReviewRepository reviews;
    private final DrlClassRepository classes;
    private final DrlDossierRepository dossiers;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;
    private final ManagedDocuments documents;
    private final ManagedFiles files;
    private final TransactionTemplate tx;

    public DrlRecordReviewService(DrlReviewRepository reviews, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, StudentReferenceSource students,
            ManagedDocuments documents, ManagedFiles files, PlatformTransactionManager manager) {
        this.reviews = reviews;
        this.classes = classes;
        this.dossiers = dossiers;
        this.authz = authz;
        this.students = students;
        this.documents = documents;
        this.files = files;
        this.tx = new TransactionTemplate(manager);
    }

    public static void requireReview(FoundationAuthzPort authz, long actor) {
        var decision = authz.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review");
        if (decision == null) {
            throw DrlProblem.publicFailure(403, "PERMISSION_DENIED");
        }
        if (!decision.allowed()) {
            throw DrlProblem.forbidden(decision);
        }
    }

    public static boolean requireListReader(FoundationAuthzPort port, long actor) {
        var review = port.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review");
        if (review != null && review.allowed()) return true;
        var approve = port.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.approve");
        if (approve != null && approve.allowed()) return false;
        throw pbl6.ctsv.drl.authz.DrlAccess.denied(review, approve);
    }

    public DrlReviewResponse.Collection list(long roundId, int page, int size, long actor) {
        return tx.execute(status -> {
            boolean review = requireListReader(authz, actor);
            long count = reviews.count(roundId);
            if (!review && count == 0) {
                var read = authz.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.read");
                if (read == null || !read.allowed()) throw DrlProblem.notFound();
            }
            var rows = reviews.page(roundId, page, size);
            var ids = rows.stream().map(Row::classId).collect(Collectors.toSet());
            var names = students.classIdentities(ids);
            var items = rows.stream().map(row -> {
                var name = identity(names.get(row.classId()));
                return new DrlReviewResponse.ClassItem(DrlWire.id(roundId), DrlWire.id(row.id()), name.code(),
                        name.name(), row.signedAt(), row.confirmedAt(), row.confirmerId(), List.of());
            }).toList();
            return new DrlReviewResponse.Collection(items, DrlPaging.of(page, size, count), List.of());
        });
    }

    private static TrainingClass identity(TrainingClass value) {
        if (value == null) {
            throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Thiếu thông tin lớp sinh hoạt.");
        }
        return value;
    }

    public DrlReviewResponse.Detail detail(long roundId, long classRoundId, long actor) {
        return tx.execute(status -> {
            var access = readAccess(roundId, classRoundId, actor);
            var row = access.row();
            var pair = current(classRoundId);
            var name = identity(students.classIdentities(Set.of(row.classId())).get(row.classId()));
            return new DrlReviewResponse.Detail(DrlWire.id(roundId), DrlWire.id(classRoundId), name.code(),
                    name.name(), 5, 5, row.signedAt(), evidence(pair.minutes()), evidence(pair.summary()),
                    row.confirmedAt(), row.confirmerId(),
                    access.reader() == Reader.REVIEW && row.open() && row.confirmedAt() == null ? List.of("review") : List.of());
        });
    }

    public ManagedFiles.Pdf readPdf(long roundId, long classRoundId, int type, long actor) {
        var pair = tx.execute(status -> {
            readAccess(roundId, classRoundId, actor);
            return current(classRoundId);
        });
        var pdf = readVerified(switch (type) {
            case 1 -> pair.minutes();
            case 2 -> pair.summary();
            default -> throw DrlProblem.invalidField("documentType", "Loại tài liệu không hợp lệ.");
        });
        tx.executeWithoutResult(status -> {
            readAccess(roundId, classRoundId, actor);
            requireUnchanged(classRoundId, pair);
        });
        return pdf;
    }

    public DrlReviewResponse.Confirmation confirm(long roundId, long classRoundId, long actor) {
        var pair = tx.execute(status -> {
            var row = locked(roundId, classRoundId, actor, false);
            if (row.confirmedAt() != null) {
                return null;
            }
            requireOpen(row);
            return current(classRoundId);
        });
        if (pair != null) {
            readVerified(pair.minutes());
            readVerified(pair.summary());
        }
        return tx.execute(status -> {
            var row = locked(roundId, classRoundId, actor, true);
            boolean replayed = row.confirmedAt() != null;
            if (!replayed) {
                requireOpen(row);
                requireUnchanged(classRoundId, pair);
                reviews.confirm(roundId, classRoundId, actor);
                row = reviews.require(roundId, classRoundId);
            }
            return new DrlReviewResponse.Confirmation(DrlWire.id(row.id()), row.confirmedAt(), row.confirmerId(), replayed);
        });
    }

    private enum Reader { REVIEW, ADJUST, APPROVE }

    private static Reader reader(FoundationAuthzPort port, long actor) {
        var review = port.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review");
        if (review != null && review.allowed()) {
            return Reader.REVIEW;
        }
        var adjust = port.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.adjust");
        if (adjust != null && adjust.allowed()) {
            return Reader.ADJUST;
        }
        var approve = port.checkManagement(actor, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.approve");
        if (approve != null && approve.allowed()) {
            return Reader.APPROVE;
        }
        for (var decision : new FoundationAuthzPort.AuthorizationDecision[]{review, adjust, approve}) {
            if (decision != null && decision.reason() != FoundationAuthzPort.DenialReason.PERMISSION_DENIED) {
                throw DrlProblem.forbidden(decision);
            }
        }
        throw DrlProblem.publicFailure(403, "PERMISSION_DENIED");
    }

    public static void requireReader(FoundationAuthzPort port, long actor) {
        reader(port, actor);
    }

    private record ReadAccess(Row row, Reader reader) {}

    private ReadAccess readAccess(long roundId, long classRoundId, long actor) {
        requireReader(authz, actor);
        lock(roundId, classRoundId, false);
        var grant = reader(authz, actor);
        var row = reviews.require(roundId, classRoundId);
        return new ReadAccess(row, grant);
    }

    private Row locked(long roundId, long classRoundId, long actor, boolean exclusive) {
        requireReview(authz, actor);
        lock(roundId, classRoundId, exclusive);
        requireReview(authz, actor);
        return reviews.require(roundId, classRoundId);
    }

    private void lock(long roundId, long classRoundId, boolean exclusive) {
        var initial = classes.find(classRoundId).filter(row -> row.roundId() == roundId)
                .orElseThrow(DrlProblem::notFound);
        classes.lockClass(initial, exclusive);
    }

    private static void requireOpen(Row row) {
        if (!row.open()) {
            throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Đợt không còn mở.");
        }
    }

    private void requireUnchanged(long classRoundId, Pair expected) {
        if (!current(classRoundId).equals(expected)) {
            throw integrity();
        }
    }

    private Pair current(long classRoundId) {
        if (documents == null || files == null) {
            throw DrlProblem.publicFailure(503, "STORAGE_UNAVAILABLE");
        }
        var links = dossiers.links(classRoundId);
        if (links.size() != 2 || links.getFirst().type() != 1 || links.getLast().type() != 2
                || links.getFirst().versionId() == links.getLast().versionId()) {
            throw integrity();
        }
        try {
            var originals = documents.describe("DRL", links.stream().map(DrlDossierRepository.Link::versionId).toList());
            var minutes = signed(originals, links.getFirst(), "BIEN_BAN", Set.of("lop_truong", "gvcn"));
            var summary = signed(originals, links.getLast(), "BANG_TONG_HOP", Set.of("lop_truong", "gvcn", "khoa"));
            if (originals.size() != 2 || minutes.documentId() == summary.documentId()
                    || minutes.snapshotSha256() == null || !minutes.snapshotSha256().equals(summary.snapshotSha256())) {
                throw integrity();
            }
            return new Pair(minutes, summary);
        } catch (ManagedDocuments.Problem failure) {
            throw DrlProblem.publicFailure(failure.status(), failure.code());
        } catch (FileProblem failure) {
            throw fileFailure(failure);
        }
    }

    private Document signed(List<Document> originals, DrlDossierRepository.Link link, String type, Set<String> roles) {
        var original = originals.stream().filter(doc -> doc.versionId() == link.versionId() && type.equals(doc.type()))
                .findFirst().orElseThrow(DrlRecordReviewService::integrity);
        var document = dossiers.current(documents, original);
        if (document.requestId() == null || document.fileId() == original.fileId()
                || document.slots().size() != roles.size()
                || !roles.equals(document.slots().stream().map(ManagedDocuments.Slot::role).collect(Collectors.toSet()))
                || document.slots().stream().anyMatch(slot -> !"signed".equals(slot.state()))) {
            throw integrity();
        }
        var scoped = files.describeScoped(document.fileId());
        if (!DrlDossierService.FILE_SCOPE.equals(scoped.scope()) || !scoped.file().ready()
                || document.sha256() == null || !document.sha256().equalsIgnoreCase(scoped.file().sha256())) {
            throw integrity();
        }
        return document;
    }

    private ManagedFiles.Pdf readVerified(Document document) {
        try {
            var pdf = files.read(document.fileId());
            if (pdf.id() != document.fileId() || pdf.bytes().length != document.size()
                    || !CaPdfPreflight.sha256(pdf.bytes()).equalsIgnoreCase(document.sha256())) {
                throw integrity();
            }
            return pdf;
        } catch (FileProblem failure) {
            throw fileFailure(failure);
        } catch (IllegalStateException failure) {
            throw integrity();
        }
    }

    private static DrlProblem fileFailure(FileProblem failure) {
        return failure.status() == 503 ? DrlProblem.publicFailure(503, "STORAGE_UNAVAILABLE") : integrity();
    }

    private static DrlProblem integrity() {
        return DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Không xác minh được hai bản PDF đã ký.");
    }

    private static DrlReviewResponse.PdfEvidence evidence(Document document) {
        return new DrlReviewResponse.PdfEvidence(DrlWire.id(document.documentId()), DrlWire.id(document.fileId()),
                document.fileName(), "application/pdf", document.sha256(), Long.toString(document.size()),
                document.pageCount(), List.of("viewAttachment", "downloadPdf"));
    }
}
