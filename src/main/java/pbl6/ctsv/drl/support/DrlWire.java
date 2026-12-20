package pbl6.ctsv.drl.support;

import java.text.Normalizer;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;

/** Shared wire status, timestamp and bigint-string formatting helpers for DRL. */
public final class DrlWire {
    private static final DateTimeFormatter WIRE_TIME = new DateTimeFormatterBuilder().appendInstant(7).toFormatter();
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    public enum RoundStatus { DRAFT, OPEN, PUBLISHED }

    private DrlWire() {}

    public static RoundStatus roundStatus(int status) {
        return switch (status) {
            case 0 -> RoundStatus.DRAFT;
            case 1 -> RoundStatus.OPEN;
            case 2 -> RoundStatus.PUBLISHED;
            default -> throw new DataIntegrityViolationException("Unexpected DRL round status");
        };
    }

    public static int statusValue(RoundStatus status) {
        return switch (status) {
            case DRAFT -> 0;
            case OPEN -> 1;
            case PUBLISHED -> 2;
        };
    }

    public static String trimText(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && whitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && whitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    // Unicode White_Space, matching the trim set in RL_TaoBieuMau.
    private static boolean whitespace(char c) {
        return Character.isSpaceChar(c) || c == '\u0085' || (c >= '\t' && c <= '\r');
    }

    public static String wire(Instant instant) {
        return instant == null ? null : WIRE_TIME.format(instant);
    }

    public static String id(long value) {
        return Long.toString(value);
    }

    public static String id(Long value) {
        return value == null ? null : Long.toString(value);
    }

    public static String fold(String text) {
        if (text == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(decomposed).replaceAll("").replace('đ', 'd');
    }
}
