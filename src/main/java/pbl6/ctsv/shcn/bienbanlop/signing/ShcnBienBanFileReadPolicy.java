package pbl6.ctsv.shcn.bienbanlop.signing;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

public final class ShcnBienBanFileReadPolicy implements FileReadPolicy {
    private final BienBanSigningRepository repo;
    private final BienBanLopRepository minutes;
    private final XemLichRepository participants;
    private final BienBanSigningAccess access;

    public ShcnBienBanFileReadPolicy(BienBanSigningRepository repo, BienBanLopRepository minutes,
            XemLichRepository participants, BienBanSigningAccess access) {
        this.repo = repo;
        this.minutes = minutes;
        this.participants = participants;
        this.access = access;
    }

    @Override
    public boolean canRead(long file, FoundationAccess.Identity identity) {
        if (!repo.ownsFile(file))
            return false;
        if (!participants.permissions(identity).has(pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.READ))
            throw new FoundationAccess.Failure(403, "FORBIDDEN", null);
        for (var link : repo.fileLinks(file)) {
            var c = minutes.context(participants.source(), link.schedule(), false);
            if (c != null && "DA_PHAT_HANH".equals(c.trangThaiDot()) && access.actor(identity, c).read())
                return true;
        }
        // Throw for this module's files, preventing the shared legacy uploader fallback.
        throw new FoundationAccess.Failure(404, "NOT_FOUND", null);
    }
}
