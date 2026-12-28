package pbl6.ctsv.shcn.phancongtonghop.signing;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;

/** Original PDFs and verified BGH outputs use the same current school-wide read permission. */
public final class ShcnTongHopFileReadPolicy implements FileReadPolicy {
    private final PhanCongTongHopReferencePort reference;
    private final PhanCongTongHopRepository repository;

    public ShcnTongHopFileReadPolicy(PhanCongTongHopReferencePort reference,
            PhanCongTongHopRepository repository) {
        this.reference = reference;
        this.repository = repository;
    }

    @Override
    public boolean ownsLegacy(long file) {
        return repository.ownsFile(file);
    }

    @Override
    public boolean canRead(long file, FoundationAccess.Identity identity) {
        if (!repository.ownsFile(file))
            return false;
        // Once linked to SHCN, uploader ownership must not bypass a revoked business permission
        // through the Shared Files fallback for otherwise unbound uploads.
        var actor = reference.quyen(identity);
        if (!actor.read() || repository.fileStates(file).stream().noneMatch(actor::canView))
            throw new FoundationAccess.Failure(404, "NOT_FOUND", null);
        return true;
    }
}
