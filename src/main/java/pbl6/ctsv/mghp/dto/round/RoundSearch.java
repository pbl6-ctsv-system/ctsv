package pbl6.ctsv.mghp.dto.round;

public record RoundSearch(String academicYear, Long semesterId, Long roundId) {
    public static String year(String value) {
        if (value != null && (value.isBlank() || value.length() > 512 || !value.equals(value.strip())
                || value.codePoints().anyMatch(Character::isISOControl)))
            throw new IllegalArgumentException("academicYear");
        return value;
    }

    public RoundSearch {
        year(academicYear);
    }

    public static final RoundSearch ALL = new RoundSearch(null, null, null);

}
