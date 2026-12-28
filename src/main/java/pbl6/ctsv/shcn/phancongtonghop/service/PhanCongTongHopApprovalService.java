package pbl6.ctsv.shcn.phancongtonghop.service;

import java.time.*;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.TongHopChiTietDTO;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Quyen;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository.Document;
import pbl6.ctsv.shcn.phancongtonghop.signing.TongHopSigningInitRepository;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.Lenh;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;

public final class PhanCongTongHopApprovalService {
    private final PhanCongTongHopService service;
    private final PhanCongTongHopRepository repository;
    private final TongHopSigningInitRepository signing;
    private final PhanCongSigningOptions options;
    private final ManagedFiles files;
    private final Clock clock;

    public PhanCongTongHopApprovalService(PhanCongTongHopService service, PhanCongTongHopRepository repository,
            TongHopSigningInitRepository signing, PhanCongSigningOptions options, ManagedFiles files,
            Clock clock) {
        this.service = service;
        this.repository = repository;
        this.signing = signing;
        this.options = options;
        this.files = files;
        this.clock = clock;
    }

    private record Prepared(Lenh command, Document document) {
    }

    public TongHopChiTietDTO xacNhan(AuthAccess.Principal principal, long id, Supplier<Lenh> input) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Approval owns its local transaction");
        var plan = service.thucHien(principal, Quyen.CONFIRM, actor -> {
            var cmd = input.get();
            var root = service.locked(id, cmd.expectedVersion(), "CHO_PHO_PHONG_XAC_NHAN");
            return new Prepared(cmd, repository.document(root).orElseThrow(() -> conflict("FILE_NOT_READY")));
        });
        // Metadata readiness is checked outside the SQL transaction; no file/provider I/O under locks.
        if (files == null || plan.document().fileId() == null)
            throw conflict("FILE_NOT_READY");
        try {
            if (!files.describe(plan.document().fileId()).ready())
                throw conflict("FILE_NOT_READY");
        } catch (FileProblem e) {
            if (e.status() == 404)
                throw conflict("FILE_NOT_READY");
            throw e;
        }
        return service.thucHien(principal, Quyen.CONFIRM, actor -> {
            var root = service.locked(id, plan.command().expectedVersion(), "CHO_PHO_PHONG_XAC_NHAN");
            var doc = repository.document(root).orElseThrow(() -> conflict("FILE_NOT_READY"));
            if (!doc.equals(plan.document()))
                throw conflict("VERSION_CONFLICT");
            var signingPlan = options.resolvePreparation();
            var now = OffsetDateTime.now(clock);
            repository.review(doc.versionId(), actor.userId(), true, plan.command().ghiChu(), now);
            signing.prepare(doc.versionId(), actor.userId(), signingPlan, now);
            repository.approve(id, plan.command().expectedVersion(), actor.accountId(), true, null, now);
            repository.audit(actor.userId(), "SHCN_TONG_HOP_DEPUTY_CONFIRM", id, plan.command().ghiChu());
            return service.chiTiet(actor, id);
        });
    }

    public TongHopChiTietDTO traLai(AuthAccess.Principal principal, long id, Supplier<Lenh> input) {
        return service.thucHien(principal, Quyen.CONFIRM, actor -> {
            var cmd = input.get();
            var root = service.locked(id, cmd.expectedVersion(), "CHO_PHO_PHONG_XAC_NHAN");
            var doc = repository.document(root).orElseThrow(() -> conflict("FILE_NOT_READY"));
            var now = OffsetDateTime.now(clock);
            repository.review(doc.versionId(), actor.userId(), false, cmd.lyDoTraLai(), now);
            repository.approve(id, cmd.expectedVersion(), actor.accountId(), false, cmd.lyDoTraLai(), now);
            repository.audit(actor.userId(), "SHCN_TONG_HOP_DEPUTY_RETURN", id, cmd.lyDoTraLai());
            return service.chiTiet(actor, id);
        });
    }
}
