package pbl6.ctsv.mghp.configuration;

import java.util.List;

/** Read filters only: never alters a round, its calendar or its closed source. */
public record RoundSearch(String academicYear, Long semesterId, Long roundId) {
    public static String year(String value) {
        if (value != null && (value.isBlank() || value.length() > 512 || !value.equals(value.strip())
                || value.codePoints().anyMatch(Character::isISOControl)))
            throw new IllegalArgumentException("academicYear");
        return value;
    }
    public RoundSearch { year(academicYear); }
    public static final RoundSearch ALL = new RoundSearch(null, null, null);
    public String sql(String round, List<Object> args) {
        String where="";
        if (academicYear != null) {
            where+=" AND EXISTS(SELECT 1 FROM dbo.hoc_ky sy WHERE sy.id="+round+".hoc_ky_id AND ";
            if ("__unassigned__".equals(academicYear)) where+="NULLIF(LTRIM(RTRIM(sy.nam_hoc_nguon)),N'') IS NULL)";
            else { where+="LTRIM(RTRIM(sy.nam_hoc_nguon))=?)"; args.add(academicYear); }
        }
        if (semesterId != null) { where+=" AND "+round+".hoc_ky_id=?"; args.add(semesterId); }
        if (roundId != null) { where+=" AND "+round+".id=?"; args.add(roundId); }
        return where;
    }
}
