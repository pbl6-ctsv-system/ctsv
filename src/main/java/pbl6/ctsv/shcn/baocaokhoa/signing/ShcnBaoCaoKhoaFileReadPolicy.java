package pbl6.ctsv.shcn.baocaokhoa.signing;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaVisibility;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

public final class ShcnBaoCaoKhoaFileReadPolicy implements FileReadPolicy {
    private final BaoCaoKhoaSigningRepository repo;
    private final BaoCaoKhoaRepository reports;
    private final XemLichRepository participants;

    public ShcnBaoCaoKhoaFileReadPolicy(BaoCaoKhoaSigningRepository repo, BaoCaoKhoaRepository reports,
            XemLichRepository participants) {
        this.repo = repo;
        this.reports = reports;
        this.participants = participants;
    }

    @Override
    public boolean canRead(long file, FoundationAccess.Identity identity) {
        if (!repo.ownsFile(file))
            return false;
        var permissions = reports.permissions(identity);
        for (var link : repo.fileLinks(file)) {
            var row = reports.find(link.report(), false);
            if (row == null)
                continue;
            var context = reports.context(participants.source(), row.getMaDot(), row.getMaKhoa());
            if (context == null || !"DA_PHAT_HANH".equals(context.trangThaiDot()))
                continue;
            boolean prepare = permissions.prepare()
                    && reports.secretaryScopes(identity, participants.source()).contains(row.getMaKhoa());
            if (BaoCaoKhoaVisibility.allowed(row.getTrangThai(),
                    repo.facultyReader(identity, participants.source(), row.getMaKhoa()), prepare,
                    permissions.specialist()))
                return true;
        }
        // Prevent the shared uploader fallback from bypassing the faculty/submission boundary.
        throw new FoundationAccess.Failure(404, "NOT_FOUND", null);
    }
}
