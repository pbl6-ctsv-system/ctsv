package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort.*;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;

public class ShcnFacultyAccess {
    public static final String SECRETARY_MANAGE = "shcn.baoCaoKhoa.manage";
    private final ShcnFacultyHeadSource heads;
    private final FoundationAuthzPort authz;
    private final ShcnSecretarySource secretaries;

    public ShcnFacultyAccess(ShcnFacultyHeadSource heads, FoundationAuthzPort authz) {
        this(heads, authz, ShcnSecretarySource.none());
    }

    public ShcnFacultyAccess(ShcnFacultyHeadSource heads, FoundationAuthzPort authz,
            ShcnSecretarySource secretaries) {
        this.heads = heads;
        this.authz = authz;
        this.secretaries = Objects.requireNonNull(secretaries);
    }

    public Set<String> secretaryScopes(long user) {
        var duties = secretaries.resolve(user);
        if (duties.isEmpty())
            return Set.of();
        for (var duty : duties)
            if (duty.userId() != user || duty.staffId() <= 0 || duty.unitId() <= 0 || duty.facultyCode() == null
                    || duty.facultyCode().isBlank())
                throw new ShcnParticipantRolePort.Failure();
        if (!authz.checkDynamic(KHOA, SHCN, SECRETARY_MANAGE).allowed())
            return Set.of();
        var result = new LinkedHashSet<String>();
        duties.forEach(d -> result.add(d.facultyCode()));
        return Set.copyOf(result);
    }

    public Actor assignments(FoundationAccess.Identity who) {
        var duties = heads.resolve(who.userId());
        if (duties.isEmpty())
            return new Actor(who.userId(), who.principal().accountId().toString(), false, false, false,
                    List.of());
        var decision = authz.checkDynamic(KHOA, SHCN, "shcn.phanCongKhoa.manage");
        if (!decision.allowed())
            throw PhanCongKhoaFailure.authorization(decision);
        return new Actor(who.userId(), who.principal().accountId().toString(), true, true, true, duties.stream()
                .map(h -> new Khoa(h.unitId(), h.code(), h.name(), true, true, true, true)).toList());
    }

    public record HeadMenu(boolean reports, boolean assignments) {
        public static final HeadMenu NONE = new HeadMenu(false, false);
    }

    public HeadMenu headMenu(long user) {
        var duties = heads.resolve(user);
        if (duties.isEmpty())
            return HeadMenu.NONE;
        boolean reports = !reportScopes(duties).isEmpty();
        boolean assignments = authz.checkDynamic(KHOA, SHCN, "shcn.phanCongKhoa.manage").allowed();
        return new HeadMenu(reports, assignments);
    }

    public Set<String> reportScopes(long user) {
        return reportScopes(heads.resolve(user));
    }

    private Set<String> reportScopes(List<ShcnFacultyHeadSource.Head> duties) {
        if (duties.isEmpty() || !authz.checkDynamic(KHOA, SHCN, "shcn.baoCaoKhoa.signTruongKhoa").allowed())
            return Set.of();
        var result = new LinkedHashSet<String>();
        duties.forEach(h -> result.add(h.code()));
        return Set.copyOf(result);
    }
}
