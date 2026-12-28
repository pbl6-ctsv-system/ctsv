package pbl6.ctsv.shcn.baocaokhoa.signing;

import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Context;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;

public class BaoCaoKhoaSigningAccess {
    public record Actor(long userId, boolean read, boolean first, boolean second, String code,
            boolean firstPermission, boolean secondPermission) {
    }

    private final ShcnParticipantRolePort roles;
    private final XemLichRepository participants;
    private final BaoCaoKhoaRepository reports;
    private final BaoCaoKhoaSigningRepository repo;

    public BaoCaoKhoaSigningAccess(ShcnParticipantRolePort roles, XemLichRepository participants,
            BaoCaoKhoaRepository reports, BaoCaoKhoaSigningRepository repo) {
        this.roles = roles;
        this.participants = participants;
        this.reports = reports;
        this.repo = repo;
    }

    public Actor actor(FoundationAccess.Identity who, Context context) {
        var read = reports.permissions(who);
        long source = participants.source();
        var first = repo.facultyScopes(who, source, "shcn_thu_ky_khoa", FIRST);
        var second = repo.facultyScopes(who, source, "shcn_truong_khoa", SECOND);
        var staff = roles.resolveStaffIdentity(who.userId());
        String code = staff.filter(s -> s.userId() == who.userId())
                .map(ShcnParticipantRolePort.StaffIdentity::maCb).orElse(null);
        boolean faculty = read.read() && (second.contains(context.maKhoa()) || roles
                .resolveFacultyRoleScopes(who.userId(), "shcn.baoCaoKhoa.read").contains(context.maKhoa()));
        return new Actor(who.userId(), faculty || read.specialist(),
                code != null && first.contains(context.maKhoa()),
                code != null && second.contains(context.maKhoa()), code, !first.isEmpty(), !second.isEmpty());
    }

    public void require(Actor actor, int order) {
        if (!(order == 1 ? actor.firstPermission() : actor.secondPermission()))
            throw new BaoCaoKhoaFailure(403, "FORBIDDEN");
        if (!(order == 1 ? actor.first() : actor.second()))
            throw new BaoCaoKhoaFailure(404, "NOT_FOUND");
    }
}
