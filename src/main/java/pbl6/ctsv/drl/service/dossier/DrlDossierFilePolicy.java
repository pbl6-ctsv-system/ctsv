package pbl6.ctsv.drl.service.dossier;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.FileReadPolicy;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

/** Runs in Shared's caller transaction, both before and after private-file I/O. No owner fallback. */
public final class DrlDossierFilePolicy implements FileReadPolicy {
    private final DrlClassRepository classes;
    private final DrlDossierRepository store;
    private final ManagedDocuments documents;
    private final FoundationAuthzPort authz;
    private final StaffReferenceSource staff;
    public DrlDossierFilePolicy(DrlClassRepository classes, DrlDossierRepository store, ManagedDocuments documents,
                                FoundationAuthzPort authz, StaffReferenceSource staff) {
        this.classes = classes;
        this.store = store;
        this.documents = documents;
        this.authz = authz;
        this.staff = staff;
    }

    @Override
    public String scope() {
        return DrlDossierService.FILE_SCOPE;
    }

    @Override
    public boolean canRead(long fileId, FoundationAccess.Identity identity) {
        try {
            var document = documents.findByAnyFile("DRL", fileId).orElse(null);
            if (document == null) {
                return false;
            }
            Long id = store.classForVersion(document.versionId()).orElse(null);
            if (id == null) {
                return false;
            }
            var initial = classes.find(id).orElse(null);
            if (initial == null || initial.status() == RoundStatus.DRAFT) {
                return false;
            }
            classes.lockClass(initial, false);
            var row = classes.find(id).orElse(null);
            if (row == null || row.status() == RoundStatus.DRAFT) {
                return false;
            }
            var state = store.state(id);
            if (state.createdAt() == null || store.links(id).stream().noneMatch(link -> link.versionId() == document.versionId())) {
                return false;
            }
            if (store.current(documents, document).fileId() != fileId) {
                return false;
            }
            var staffIds = new HashSet<Long>();
            if (row.advisorId() != null) {
                staffIds.add(row.advisorId());
            }
            if (state.representativeId() != null) {
                staffIds.add(state.representativeId());
            }
            var people = staffIds.isEmpty() ? Map.<Long, StaffReferenceSource.Staff>of() : staff.staffIdentities(staffIds);
            var now = classes.serverTime();
            boolean classVisible = row.classStartAt() == null || now == null || !now.isBefore(row.classStartAt());
            var decisions = new ArrayList<AuthorizationDecision>();
            if (classVisible && identity.studentId() != null && identity.studentId().equals(row.leaderId())) {
                decisions.add(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"));
            }
            if (classVisible && row.advisorId() != null && matches(people.get(row.advisorId()), identity.userId())) {
                decisions.add(authz.checkDynamic(GVCN, DRL, "drl.class.read"));
            }
            if (state.submittedToFacultyAt() != null && state.representativeId() != null
                    && matches(people.get(state.representativeId()), identity.userId())) {
                decisions.add(authz.checkDynamic(KHOA, DRL, "drl.unit.read"));
            }
            if (state.facultySignedAt() != null) {
                var review = authz.checkManagement(identity.userId(), DRL, "drl.record.review");
                if (allowed(review)) {
                    return true;
                }
                if (specialDenial(review)) {
                    decisions.add(review);
                }
                var adjust = authz.checkManagement(identity.userId(), DRL, "drl.record.adjust");
                if (allowed(adjust)) {
                    return true;
                }
                if (specialDenial(adjust)) {
                    decisions.add(adjust);
                }
            }
            if (state.ctsvConfirmedAt() != null) {
                var approve = authz.checkManagement(identity.userId(), DRL, "drl.round.approve");
                if (allowed(approve)) {
                    return true;
                }
                if (specialDenial(approve)) {
                    decisions.add(approve);
                }
            }
            if (decisions.stream().anyMatch(value -> value != null && value.allowed())) {
                return true;
            }
            var denial = decisions.stream().filter(Objects::nonNull).findFirst().orElse(null);
            if (denial != null) {
                throw new FoundationAccess.Failure(403, denial.errorCode(), null);
            }
            return false;
        } catch (ManagedDocuments.Problem failure) {
            if (failure.status() == 409) {
                return false;
            }
            throw new FoundationAccess.Failure(503, "DEPENDENCY_UNAVAILABLE", null);
        }
    }

    private static boolean matches(StaffReferenceSource.Staff person, long userId) {
        return person != null && Objects.equals(person.userId(), userId);
    }

    private static boolean allowed(AuthorizationDecision decision) {
        return decision != null && decision.allowed();
    }

    private static boolean specialDenial(AuthorizationDecision decision) {
        return decision != null && !decision.allowed()
                && decision.reason() != FoundationAuthzPort.DenialReason.PERMISSION_DENIED;
    }
}
