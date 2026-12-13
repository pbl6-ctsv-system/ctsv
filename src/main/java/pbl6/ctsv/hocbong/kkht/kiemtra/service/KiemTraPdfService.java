package pbl6.ctsv.hocbong.kkht.kiemtra.service;

import java.util.function.LongSupplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Reuses the private file boundary. No global round.read grant or provider URL is exposed to PP. */
@Service @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class KiemTraPdfService {
    private final HocBongAccess access;
    private final KiemTraService reviews;
    private final AuthAccess auth;
    private final ObjectProvider<ManagedFiles> files;
    public KiemTraPdfService(HocBongAccess access,KiemTraService reviews,AuthAccess auth,ObjectProvider<ManagedFiles> files) {
        this.access=access; this.reviews=reviews; this.auth=auth; this.files=files;
    }
    public ManagedFiles.Pdf doc(HocBongAccess.Caller caller, LongSupplier selector) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("PDF HTTP must own transaction boundaries");
        auth.requireCtsvAccess(caller.principal(),caller.principal().accountId());
        record Context(long review, KiemTraService.CanCuPdf file, long user, Long student) {}
        var before=access.executeReviewRead(caller,a -> { long id=selector.getAsLong(); return new Context(id,reviews.bienBan(id,a),a.userId(),a.studentId()); });
        var storage=files.getIfAvailable();
        if (storage==null) throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var pdf=storage.read(before.file().fileId());
        auth.requireCtsvAccess(caller.principal(),caller.principal().accountId());
        access.executeReviewRead(new HocBongAccess.Caller(caller.principal(),null),a -> {
            var after=reviews.bienBan(before.review(),a);
            if (a.userId()!=before.user() || !java.util.Objects.equals(a.studentId(),before.student()) || !before.file().equals(after)
                    || !after.sha256().equals(pdf.sha256()) || after.fileId()!=pdf.id()) throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
            return null;
        });
        return pdf;
    }
}
