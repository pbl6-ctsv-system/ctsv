package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.dao.DataIntegrityViolationException;

public final class DrlRoundModels {
    private DrlRoundModels() {}

    public enum RoundStatus { DRAFT, OPEN, PUBLISHED }

    public record Schedule(Instant selfStartAt, Instant commonSelfDeadline, Instant classStartAt,
                           Instant classDeadline) {}

    public record CreateInput(String roundCode, String title, long semesterId, long formVersionId,
                              Schedule schedule) {}

    public record ScheduleInput(Schedule schedule, String reason) {}

    public record DeadlineInput(Instant extendedSelfDeadline, String reason) {}

    public record View(byte[] body, String etag) {
        public static View render(ObjectMapper mapper, Object value, String representation, long id,
                                  byte[] version, boolean tagged) {
            try {
                byte[] body = mapper.writeValueAsBytes(value);
                return new View(body, tagged ? strongTag(representation, id, version, body) : null);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Could not render the DRL representation", error);
            }
        }

        private static String strongTag(String representation, long id, byte[] version, byte[] body) {
            if (version == null || version.length != 8) {
                throw new DataIntegrityViolationException("Missing DRL aggregate rowversion");
            }
            var hex = HexFormat.of();
            try {
                String digest = hex.formatHex(MessageDigest.getInstance("SHA-256").digest(body));
                return "\"drl-" + representation + "-" + id + "-v1-" + hex.formatHex(version) + "-" + digest + "\"";
            } catch (NoSuchAlgorithmException unavailable) {
                throw new IllegalStateException("SHA-256 is required", unavailable);
            }
        }
    }
}
