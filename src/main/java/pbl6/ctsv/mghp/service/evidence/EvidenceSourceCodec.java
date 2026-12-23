package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeSet;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

@Component
public final class EvidenceSourceCodec {

    public final ObjectMapper json;

    public EvidenceSourceCodec(ObjectMapper json) {
        this.json = json;
    }

    public String encode(Object value) {
        try {
            return json.writeValueAsString(sorted(json.valueToTree(value)));
        }
        catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public String hash(Object value) {
        return digest("MGHP:EVIDENCE:2\n" + encode(value));
    }

    public String sourceHash(Object value, int protocol) {
        if (protocol != 2 && protocol != 3) throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
        return digest("MGHP:EVIDENCE:" + protocol + "\n" + encode(value));
    }

    public JsonNode verifySource(String payload, String expectedHash, int protocol) {
        try {
            var value = json.readTree(payload);
            if (!sourceHash(value, protocol).equals(expectedHash))
                throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
            return value;
        }
        catch (IOException failure) {
            throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
        }
    }

    public String tag(String kind, Object value) {
        return "\"" + digest(kind + "\n" + encode(value)) + "\"";
    }

    public JsonNode verify(String payload, String hash) {
        try {
            var n = json.readTree(payload);
            if (!hash(n).equals(hash))
                throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
            return n;
        }
        catch (IOException e) {
            throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
        }
    }

    private JsonNode sorted(JsonNode n) {
        if (n.isObject()) {
            var o = json.createObjectNode();
            var keys = new TreeSet<String>();
            n.fieldNames().forEachRemaining(keys::add);
            for (var k : keys)
                o.set(k, sorted(n.get(k)));
            return o;
        }
        if (n.isArray()) {
            var a = json.createArrayNode();
            n.forEach(v -> a.add(sorted(v)));
            return a;
        }
        return n;
    }

    private static String digest(String text) {
        try {
            return HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
