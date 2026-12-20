package pbl6.ctsv.drl.dto;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.dao.DataIntegrityViolationException;
import pbl6.ctsv.drl.exception.DrlProblem;

/** Serialized representation paired with its strong aggregate ETag. */
public record DrlView(byte[] body, String etag) {

    public static DrlView render(ObjectMapper mapper, Object value, String representation, long id,
                                 byte[] version, boolean tagged) {
        try {
            byte[] body = mapper.writeValueAsBytes(value);
            return new DrlView(body, tagged ? strongTag(representation, id, version, body) : null);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not render the DRL representation", error);
        }
    }

    /** Compare only after the command's scope, current permissions and any replay have been resolved. */
    public static void requireCurrentTag(String suppliedTag, String currentTag) {
        if (suppliedTag == null || !suppliedTag.equals(currentTag)) {
            throw DrlProblem.staleIfMatch();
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
