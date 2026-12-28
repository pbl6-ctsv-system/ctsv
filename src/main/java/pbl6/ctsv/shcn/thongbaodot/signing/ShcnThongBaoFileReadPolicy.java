package pbl6.ctsv.shcn.thongbaodot.signing;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;

public final class ShcnThongBaoFileReadPolicy implements FileReadPolicy {
    private final ShcnNoticeAccess access;
    private final ThongBaoDotRepository repository;

    public ShcnThongBaoFileReadPolicy(ShcnNoticeAccess access, ThongBaoDotRepository repository) {
        this.access = access;
        this.repository = repository;
    }

    @Override
    public boolean canRead(long file, FoundationAccess.Identity identity) {
        if (!repository.ownsFile(file))
            return false;
        var actor = access.allowed(identity);
        if (!actor.read() || !repository.visibleFile(file, actor.prepare()))
            throw new FoundationAccess.Failure(404, "NOT_FOUND", null);
        return true;
    }
}
