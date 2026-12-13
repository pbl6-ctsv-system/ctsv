package pbl6.ctsv.hocbong.kkht.kiemtra.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Set;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos.Gui;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

/** Strict request whitelist; actor, state and effectivity are always server-owned. */
public final class KiemTraValidator {
    public static Gui gui(JsonNode node) {
        fields(node, Set.of("revisionId", "documentId", "documentVersionId", "documentSha256", "documentEtag"));
        long revision = id(node, "revisionId"), document = id(node, "documentId"), version = id(node, "documentVersionId");
        String hash = text(node, "documentSha256"), etag = text(node, "documentEtag");
        if (!hash.matches("[a-f0-9]{64}")) throw HocBongFailure.invalid("documentSha256");
        // Same strong-header grammar as existing document commands.
        if (!etag.matches("\"[A-Za-z0-9_-]+\"")) throw HocBongFailure.invalid("documentEtag");
        return new Gui(revision, document, version, hash, etag);
    }
    public static String trangThai(String state) {
        if (state != null && !Set.of("submitted", "changes_requested", "confirmed").contains(state)) throw HocBongFailure.invalid("state");
        return state;
    }
    private static String text(JsonNode node, String key) {
        if (!node.get(key).isTextual()) throw HocBongFailure.invalid(key);
        return node.get(key).textValue();
    }
    private static long id(JsonNode node, String key) { return HocBongRequestValidator.id(key, text(node, key)); }
    public static String yeuCauSua(JsonNode node) {
        fields(node, Set.of("reason"));
        if (!node.get("reason").isTextual()) throw HocBongFailure.invalid("reason");
        String raw = node.get("reason").textValue();
        String reason = raw.strip();
        if (reason.isEmpty() || reason.length() > 2000 || raw.chars().anyMatch(c ->
                Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw HocBongFailure.invalid("reason");
        }
        return reason;
    }

    public static void xacNhan(JsonNode node) { fields(node, Set.of()); }

    private static void fields(JsonNode node, Set<String> expected) {
        if (node == null || !node.isObject()) throw HocBongFailure.invalid("body");
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(expected)) throw HocBongFailure.invalid("body");
    }

    private KiemTraValidator() {}
}
