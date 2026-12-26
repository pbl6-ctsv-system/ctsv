package pbl6.ctsv.drl.service.publication;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.publication.DrlPublicationResponse.Progress;
import pbl6.ctsv.drl.dto.publication.DrlPublicationResponse.Receipt;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

public final class DrlPublicationService {
    private final DrlPublicationRepository store;
    private final DrlReviewRepository reviews;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;
    private final TransactionTemplate tx;
    private final DrlContextualRoleContributor roles;

    public DrlPublicationService(DrlPublicationRepository store, DrlReviewRepository reviews, FoundationAuthzPort authz,
            StudentReferenceSource students, PlatformTransactionManager manager, DrlContextualRoleContributor roles) {
        this.roles = roles;
        this.store = store;
        this.reviews = reviews;
        this.authz = authz;
        this.students = students;
        this.tx = new TransactionTemplate(manager);
    }

    public boolean requirePermission(long actor, boolean approveOnly) {
        var grant = authz.checkManagement(actor, DRL, "drl.round.approve");
        if (grant != null && grant.allowed()) {
            return true;
        }
        if (approveOnly) {
            throw DrlAccess.denied(grant);
        }
        var read = authz.checkManagement(actor, DRL, "drl.round.read");
        if (read != null && read.allowed()) {
            return false;
        }
        throw DrlAccess.denied(grant, read);
    }

    private void requireVisible(long actor, long visibleClasses) {
        if (visibleClasses > 0) {
            return;
        }
        var read = authz.checkManagement(actor, DRL, "drl.round.read");
        if (read == null || !read.allowed()) {
            throw DrlProblem.notFound();
        }
    }

    public Progress progress(long actor, long round) {
        boolean approve = requirePermission(actor, false);
        var state = store.state(round);
        requireVisible(actor, state.signed());
        return new Progress(DrlWire.id(round), state.published(), state.classes(), state.sent(), state.signed(),
                state.confirmed(), state.faculties(), state.completed(), state.ballots(), state.valid(),
                approve && state.ready() ? List.of("publish") : List.of());
    }

    public DrlReviewResponse.Collection classes(long actor, long round, int page, int size) {
        return tx.execute(status -> {
            requirePermission(actor, true);
            long count = reviews.confirmedCount(round);
            requireVisible(actor, count);
            var rows = reviews.confirmedPage(round, page, size);
            var ids = rows.stream().map(DrlReviewRepository.Row::classId).collect(Collectors.toSet());
            var names = students.classIdentities(ids);
            var units = students.unitIdentities(rows.stream().map(DrlReviewRepository.Row::unitId).collect(Collectors.toSet()));
            var faculties = rows.stream().collect(Collectors.toMap(row -> DrlWire.id(row.id()), row -> {
                var unit = units.get(row.unitId());
                return Map.of("facultyRoundId", DrlWire.id(row.facultyRoundId()),
                        "facultyName", unit == null ? "Khoa " + row.facultyRoundId() : unit.name());
            }));
            var items = rows.stream().map(row -> {
                var name = names.get(row.classId());
                if (name == null) {
                    throw DrlProblem.conflict("DRL_DOSSIER_STATE_CONFLICT", "Thiếu thông tin lớp sinh hoạt.");
                }
                return new DrlReviewResponse.ClassItem(DrlWire.id(round), DrlWire.id(row.id()), name.code(),
                        name.name(), row.signedAt(), row.confirmedAt(), row.confirmerId(), List.of());
            }).toList();
            return new DrlReviewResponse.Collection(items, DrlPaging.of(page, size, count), List.of(),
                    Map.of("moduleCode", "DRL", "scope", "QUAN_LY", "faculties", faculties));
        });
    }

    public Receipt publish(long actor, long round) {
        requirePermission(actor, true);
        try {
            return tx.execute(status -> {
                store.lock(round);
                requirePermission(actor, true);
                var state = store.state(round);
                requireVisible(actor, state.confirmed());
                if (state.published()) {
                    throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt đã công bố.");
                }
                if (!state.ready()) {
                    throw DrlProblem.conflict("DRL_PUBLICATION_NOT_READY", "Chưa đủ mốc bàn giao hoặc kết quả hợp lệ.");
                }
                store.publish(round, actor, state.revision());
                roles.invalidateAfterCommit();
                return new Receipt(DrlWire.id(round), true, Long.toString(state.revision()), List.of());
            });
        } catch (DataAccessException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }
}
