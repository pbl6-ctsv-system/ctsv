package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Private operator file. Confirmation is scoped to a full export, not a permission to reset any checkpoint. */
record BaselineApproval(long sourceSystemId, DurableSyncStore.ResourceState previous, UUID sourceEpoch,
                        Map<String, String> sourceIdentities, Map<String, Long> targetMappings,
                        String approvedBy, String reason, Instant approvedAt) {
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    BaselineApproval {
        if (sourceSystemId < 1 || previous == null || sourceEpoch == null
                || sourceIdentities == null || targetMappings == null
                || sourceIdentities.size() > 10_000) {
            throw new IllegalArgumentException("Incomplete baseline scope");
        }
        sourceIdentities = Map.copyOf(sourceIdentities);
        targetMappings = Map.copyOf(targetMappings);
    }

    @Override public String toString() {
        return "BaselineApproval[sourceSystemId=" + sourceSystemId + "]";
    }

    void write(Path path) throws IOException {
        byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(this);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Review exceeds size limit");
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW);
    }

    static BaselineApproval read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Expected a private review file");
        }
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Review exceeds size limit");
            var approval = JSON.readValue(bytes, BaselineApproval.class);
            if (approval == null) throw new IllegalArgumentException("Missing review");
            approval.requireConfirmed();
            return approval;
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid baseline review file");
        }
    }

    private void requireConfirmed() {
        if (approvedBy == null || approvedBy.isBlank() || approvedBy.length() > 128
                || reason == null || reason.isBlank() || reason.length() > 512
                || approvedAt == null || approvedAt.isAfter(Instant.now())) {
            throw new IllegalArgumentException("Operator confirmation required");
        }
    }

    void verify(DurableSyncStore.Lease lease, DurableSyncStore.ResourceState state, UUID epoch) {
        requireConfirmed();
        if (!"units".equals(lease.resource) || sourceSystemId != lease.sourceId
                || !previous.equals(state) || !sourceEpoch.equals(epoch)) {
            throw changed();
        }
    }

    static Map<String, Long> mappings(Connection connection, long source) throws SQLException {
        Map<String, Long> result = new LinkedHashMap<>();
        try (var sql = connection.prepareStatement("""
                SELECT ma_dinh_danh_ben_ngoai, id FROM dbo.don_vi WITH (UPDLOCK, HOLDLOCK)
                WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai IS NOT NULL
                """)) {
            sql.setLong(1, source);
            try (var rows = sql.executeQuery()) {
                while (rows.next()) {
                    String id = rows.getString(1);
                    if (!id.matches("[1-9][0-9]{0,18}") || Long.parseLong(id) < 1
                            || result.put(id, rows.getLong(2)) != null) {
                        throw new IllegalStateException("Invalid target identity scope");
                    }
                }
            }
        }
        return result;
    }

    /** Called in the final fenced page transaction before any projection writes. */
    void verifyAndAudit(Connection connection, UUID run) throws SQLException {
        if (!targetMappings.equals(mappings(connection, sourceSystemId))) throw changed();
        int seen = 0;
        try (var sql = connection.prepareStatement("""
                SELECT x.id, x.code FROM dbo.dong_bo_trang_tam t WITH (HOLDLOCK)
                CROSS APPLY OPENJSON(t.payload, '$.items') WITH (
                    id nvarchar(32) '$.source_id', code nvarchar(128) '$.data.unit_code') x
                WHERE t.luot_id=?
                """)) {
            sql.setObject(1, run);
            try (var rows = sql.executeQuery()) {
                while (rows.next()) {
                    if (!Objects.equals(sourceIdentities.get(rows.getString(1)), rows.getString(2))) throw changed();
                    seen++;
                }
            }
        }
        if (seen != sourceIdentities.size()) throw changed();
        var details = new LinkedHashMap<String, String>();
        details.put("operator_alias", approvedBy);
        details.put("operator_confirmed_at", approvedAt.toString());
        UUID previousEpoch = previous.checkpoint() == null ? previous.incompleteEpoch() : previous.checkpoint().epoch();
        details.put("previous_epoch", String.valueOf(previousEpoch == null ? previous.bootstrapSourceEpoch() : previousEpoch));
        details.put("source_epoch", sourceEpoch.toString());
        sourceIdentities.forEach((id, code) -> details.put("source_identity:" + id, code));
        targetMappings.forEach((id, local) -> details.put("target_mapping:" + id, local.toString()));
        new AuditWriter().append(connection, sourceSystemId, "CONFIRM_BASELINE", "dong_bo_luot",
                run.toString(), reason, details);
    }

    private static IllegalStateException changed() {
        return new IllegalStateException("BASELINE_CONFIRMATION_SCOPE_CHANGED");
    }
}
