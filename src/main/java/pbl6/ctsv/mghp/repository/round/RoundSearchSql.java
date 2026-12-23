package pbl6.ctsv.mghp.repository.round;

import java.util.List;
import pbl6.ctsv.mghp.dto.round.RoundSearch;

public final class RoundSearchSql {

    private RoundSearchSql() {
    }

    public static String append(RoundSearch filter, String round, List<Object> args) {
        String where = "";
        if (filter.academicYear() != null) {
            where += " AND EXISTS(SELECT 1 FROM dbo.hoc_ky sy WHERE sy.id=" + round + ".hoc_ky_id AND ";
            if ("__unassigned__".equals(filter.academicYear()))
                where += "NULLIF(LTRIM(RTRIM(sy.nam_hoc_nguon)),N'') IS NULL)";
            else {
                where += "LTRIM(RTRIM(sy.nam_hoc_nguon))=?)";
                args.add(filter.academicYear());
            }
        }
        if (filter.semesterId() != null) {
            where += " AND " + round + ".hoc_ky_id=?";
            args.add(filter.semesterId());
        }
        if (filter.roundId() != null) {
            where += " AND " + round + ".id=?";
            args.add(filter.roundId());
        }
        return where;
    }

}
