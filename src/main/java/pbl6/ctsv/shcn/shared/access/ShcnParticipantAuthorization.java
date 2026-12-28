package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.*;
import static pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;

/** Role presence is confirmed before looking up its permissions. Object scope is checked by the caller. */
public class ShcnParticipantAuthorization {
    private final FoundationAuthzPort authz;
    private final ShcnParticipantPresence presence;
    private final java.util.function.LongFunction<Set<String>> secretaries;

    public ShcnParticipantAuthorization(FoundationAuthzPort authz, ShcnParticipantPresence presence) {
        this.authz = authz;
        this.presence = presence;
        this.secretaries = user -> Set.of();
    }

    public ShcnParticipantAuthorization(FoundationAuthzPort authz, ShcnParticipantPresence presence,
            ShcnFacultyAccess faculty) {
        this.authz = authz;
        this.presence = presence;
        this.secretaries = faculty::secretaryScopes;
    }

    public Set<String> secretaryScopes(FoundationAccess.Identity who) {
        return secretaries.apply(who.userId());
    }

    /** Legacy marker argument is retained for callers; only verified canonical duty may grant faculty work. */
    public Grants resolve(FoundationAccess.Identity who, Set<String> ignoredLegacyMarkers) {
        var facts = presence.resolve(new UserIdentity(who.userId(), who.studentId(), null));
        boolean student = facts.student() && authz.checkDynamic(SINH_VIEN, SHCN, READ_OWN).allowed();
        boolean president = facts.president()
                && authz.checkDynamic(LOP_TRUONG, SHCN, "shcn.bienBanLop.manage").allowed();
        boolean teacher = facts.teacher() && authz.checkDynamic(GVCN, SHCN, "shcn.lop.read").allowed();
        boolean sign = facts.teacher() && !facts.historyOnly()
                && authz.checkDynamic(GVCN, SHCN, SIGN).allowed();
        // These markers only drive existing SHCN query scopes. They are never sent to Authz as permission codes.
        var global = new HashSet<String>();
        if (student || teacher)
            global.add(READ_OWN);
        if (teacher || president)
            global.add(MINUTES);
        if (sign)
            global.add(SIGN);
        if (president) {
            global.add("shcn.bienBanLop.prepare");
            global.add("shcn.bienBanLop.signLopTruong");
        }
        var faculty = new HashSet<String>();
        if (!secretaryScopes(who).isEmpty()) {
            faculty.add(MINUTES);
            faculty.add(REPORTS);
        }
        return new Grants(global, Set.copyOf(faculty), president, false, teacher, sign, president, student);
    }
}
