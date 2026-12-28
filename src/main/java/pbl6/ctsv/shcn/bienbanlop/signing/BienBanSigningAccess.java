package pbl6.ctsv.shcn.bienbanlop.signing;

import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.Context;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StudentClassIdentity;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.READ;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanSigningDtos.*;

/** Object authority shared by HTTP, worker and the authenticated shared file route. Caller owns SQL TX. */
public class BienBanSigningAccess {
    private final ShcnParticipantRolePort roles;
    private final XemLichRepository participants;

    public BienBanSigningAccess(ShcnParticipantRolePort roles, XemLichRepository participants) {
        this.roles = roles;
        this.participants = participants;
    }

    public record Actor(long userId, boolean read, boolean first, boolean second, String mssv, String teacher) {
    }

    public Actor actor(FoundationAccess.Identity who, Context c) {
        Grants g = participants.permissions(who);
        StudentClassIdentity student = null;
        if (who.studentId() != null && g.president()) {
            student = roles.resolveStudentClass(who.userId(), c.maHocKy()).orElse(null);
            if (student != null && (student.userId() != who.userId() || student.studentId() != who.studentId()))
                throw BienBanLopFailure.unavailable();
        }
        boolean president = student != null && student.laLopTruong() && c.maLop().equals(student.maLop());
        var staff = roles.resolveStaffIdentity(who.userId());
        if (staff.isPresent() && staff.get().userId() != who.userId())
            throw BienBanLopFailure.unavailable();
        String teacher = staff.map(ShcnParticipantRolePort.StaffIdentity::maCb).orElse(null);
        boolean ownTeacher = teacher != null && teacher.equals(c.maGiaoVien());
        boolean teacherRead = g.lecturerRead() && teacher != null
                && (ownTeacher || roles.resolveCurrentActiveHomeroomClasses(teacher).contains(c.maLop()));
        boolean facultyRead = g.faculty().contains(READ)
                && participants.secretaryMinutesScopes(who).contains(c.maKhoa());
        boolean first = president && g.presidentManage();
        boolean second = ownTeacher && g.lecturerSign();
        return new Actor(who.userId(), president && g.presidentManage() || teacherRead || facultyRead, first,
                second, student == null ? null : student.mssv(), teacher);
    }

    public void require(Actor actor, int step) {
        if (step == 1 ? !actor.first() : !actor.second())
            throw new BienBanLopFailure(403, "FORBIDDEN");
    }
}
