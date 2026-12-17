package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Owned Foundation columns only; verified semester/process/history and local profile columns are untouched.
 * Skips redundant UPDATE statements so unchanged replays preserve {@code thoi_diem_dong_bo} and consumer fingerprints.
 */
public final class JdbcFoundationTarget implements SyncTarget {

    private static final String DEFAULT_CT26_MAPPING_VERSION = "ct26-0.1.0";
    private static final String PROGRAMS_MAPPING_VERSION = "ct26-programs-management-unit-1";
    private static final String TUITION_MAPPING_VERSION = "hocphi-4cot-1";
    private static final Set<String> RESOLVED_TEXT_REFS = Set.of("semester_code", "student_record_code");

    private final SyncResourceRegistry.ResourceSpec spec;
    private final String mappingVersion;
    private final boolean hasTextRefResolution;
    private final List<String> comparedColumns;
    private final Set<String> datetimeOffsetColumns;
    private final List<String> writeColumns;
    private final String selectExistingSql;
    private final String selectExistingBatchSql;
    private final String updateSql;
    private final String insertSql;
    private final String batchInsertSql;
    private final String selectInsertedIdsSql;
    private final String markAbsentSql;

    private record ExistingRow(long id, Map<String, Object> values) {}
    private record PendingInsert(int index, String sourceId, Map<String, Object> values, boolean present) {}
    private record PendingUpdate(long localId, Map<String, Object> values) {}

    public JdbcFoundationTarget(String resource) {
        this(SyncResourceRegistry.spec(resource));
    }

    JdbcFoundationTarget(SyncResourceRegistry.ResourceSpec spec) {
        this(spec, defaultMappingVersion(spec.resource()));
    }

    JdbcFoundationTarget(SyncResourceRegistry.ResourceSpec spec, String mappingVersion) {
        this.spec = Objects.requireNonNull(spec, "spec");
        if (spec.aggregationInput()) throw new IllegalArgumentException("Tuition inputs require full-pair aggregation");
        this.mappingVersion = Objects.requireNonNull(mappingVersion, "mappingVersion");
        validateSpecIdentifiers(spec);
        this.hasTextRefResolution = spec.fields().stream()
                .anyMatch(f -> f.ref() != null && RESOLVED_TEXT_REFS.contains(f.ref()));
        this.comparedColumns = buildComparedColumns(spec);
        this.datetimeOffsetColumns = spec.fields().stream()
                .filter(f -> f.localType() != null && f.localType().startsWith("datetimeoffset"))
                .map(SyncResourceRegistry.Field::target)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.writeColumns = buildWriteColumns(comparedColumns);
        this.selectExistingSql = buildSelectExistingSql(spec.target(), comparedColumns);
        this.selectExistingBatchSql = buildSelectExistingBatchSql(spec.target(), comparedColumns);
        this.updateSql = buildUpdateSql(spec.target(), writeColumns);
        this.insertSql = buildInsertSql(spec.target(), writeColumns, true);
        this.batchInsertSql = buildInsertSql(spec.target(), writeColumns, false);
        this.selectInsertedIdsSql = "SELECT [ma_dinh_danh_ben_ngoai],id FROM dbo.[" + spec.target()
                + "] WHERE he_thong_nguon_id=? AND he_thong_nguon_id IS NOT NULL"
                + " AND [ma_dinh_danh_ben_ngoai] IS NOT NULL"
                + " AND [ma_dinh_danh_ben_ngoai] IN (SELECT [id] FROM OPENJSON(?) WITH ([id] nvarchar(128) '$'))";
        this.markAbsentSql = buildMarkAbsentSql(spec.target());
    }

    @Override
    public String resource() {
        return spec.resource();
    }

    @Override
    public boolean hasMappings(Connection c, long source) throws SQLException {
        String sql = "SELECT TOP(1) id FROM dbo.[" + spec.target()
                + "] WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IS NOT NULL";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, source);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }

    @Override
    public boolean needsCompleteExport() {
        return "class-officers".equals(resource());
    }

    @Override
    public void releaseChangedKeys(Connection connection, long source, UUID run) throws SQLException {
        if (!needsCompleteExport()) {
            return;
        }
        // CT orders by source ID, not by dependency between old and new unique keys.
        // Release only changed/deleted assignments. Unchanged rows must retain their sync timestamp.
        try (var statement = connection.prepareStatement("""
                UPDATE p SET dang_hien_dien_nguon = 0,
                    thoi_diem_dong_bo = SYSUTCDATETIME(), thoi_diem_cap_nhat = SYSUTCDATETIME()
                FROM dbo.dong_bo_trang_tam t
                CROSS APPLY OPENJSON(t.payload, '$.items') WITH (
                    source_id nvarchar(128) '$.source_id',
                    operation varchar(12) '$.operation',
                    class_id nvarchar(512) '$.data.class_source_id',
                    plan_id nvarchar(512) '$.data.plan_source_id',
                    student_id nvarchar(512) '$.data.student_source_id',
                    code nvarchar(64) '$.data.position_code'
                ) x
                JOIN dbo.phan_cong_lop p ON p.ma_dinh_danh_ben_ngoai = x.source_id
                WHERE t.luot_id = ? AND p.he_thong_nguon_id = ? AND p.dang_hien_dien_nguon = 1
                  AND (x.operation = 'delete'
                    OR p.lop_id_goc_nguon IS DISTINCT FROM x.class_id
                    OR p.hoc_ky_id_goc_nguon IS DISTINCT FROM x.plan_id
                    OR p.sinh_vien_id_goc_nguon IS DISTINCT FROM x.student_id
                    OR p.ma_chuc_vu_nguon IS DISTINCT FROM x.code)
                """)) {
            statement.setObject(1, run);
            statement.setLong(2, source);
            statement.executeUpdate();
        }
    }

    @Override
    public Applied applyChange(Connection c, long source, JsonNode item) throws SQLException {
        return applyChangeInternal(c, source, item, false);
    }

    @Override
    public Applied applyChangeWithVerifiedParents(Connection c, long source, JsonNode item) throws SQLException {
        return applyChangeInternal(c, source, item, true);
    }

    @Override
    public List<Applied> applyBatchWithVerifiedParents(Connection c, long source, List<JsonNode> items)
            throws SQLException {
        if (items.isEmpty()) {
            return List.of();
        }
        if (hasTextRefResolution) {
            return SyncTarget.super.applyBatchWithVerifiedParents(c, source, items);
        }
        var sourceIds = new ArrayList<String>(items.size());
        var seenInBatch = new java.util.HashSet<String>(items.size() * 2);
        for (JsonNode item : items) {
            String sid = Long.toString(CtSchema.number(item.path("source_id")));
            if (!seenInBatch.add(sid)) {
                return SyncTarget.super.applyBatchWithVerifiedParents(c, source, items);
            }
            sourceIds.add(sid);
        }

        Map<String, ExistingRow> existingBySourceId = findExistingRowsBatch(c, source, sourceIds);
        Map<String, Map<String, Long>> parentIds = findParentIdsBatch(c, source, items);

        var results = new ArrayList<Applied>(Collections.nCopies(items.size(), null));
        var toDelete = new ArrayList<String>();
        var toInsert = new ArrayList<PendingInsert>();
        var toUpdate = new ArrayList<PendingUpdate>();

        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            String sourceId = sourceIds.get(i);
            ExistingRow existing = existingBySourceId.get(sourceId);
            if ("delete".equals(item.path("operation").asText())) {
                if (existing != null) {
                    toDelete.add(sourceId);
                    results.set(i, new Applied(existing.id(), false));
                }
                continue;
            }
            Map<String, Object> incoming = buildIncomingValues(c, source, sourceId, item.path("data"), true, parentIds);
            boolean present = (Boolean) incoming.get("dang_hien_dien_nguon");
            if (existing == null) {
                toInsert.add(new PendingInsert(i, sourceId, incoming, present));
            } else {
                if (hasEffectiveChange(existing.values(), incoming)) {
                    toUpdate.add(new PendingUpdate(existing.id(), incoming));
                }
                results.set(i, new Applied(existing.id(), present));
            }
        }

        if (!toDelete.isEmpty()) {
            try (PreparedStatement s = c.prepareStatement(markAbsentSql)) {
                for (String delId : toDelete) {
                    s.setLong(1, source);
                    s.setString(2, delId);
                    s.addBatch();
                }
                s.executeBatch();
            }
        }
        if (!toUpdate.isEmpty()) {
            for (int start = 0; start < toUpdate.size(); start += 500) {
                executeUpdateChunk(c, toUpdate.subList(start, Math.min(start + 500, toUpdate.size())));
            }
        }
        if (!toInsert.isEmpty()) {
            var insertedSourceIds = new ArrayList<String>(toInsert.size());
            for (PendingInsert ins : toInsert) {
                insertedSourceIds.add(ins.sourceId());
            }
            for (int start = 0; start < toInsert.size(); start += 500) {
                executeInsertChunk(c, source, toInsert.subList(start, Math.min(start + 500, toInsert.size())));
            }
            var insertedIds = new java.util.HashMap<String, Long>(toInsert.size() * 2);
            try (PreparedStatement s = c.prepareStatement(selectInsertedIdsSql)) {
                s.setLong(1, source);
                s.setNString(2, toJsonStringArray(insertedSourceIds));
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        insertedIds.put(r.getString(1), r.getLong(2));
                    }
                }
            }
            for (PendingInsert ins : toInsert) {
                Long localId = insertedIds.get(ins.sourceId());
                if (localId == null) {
                    throw new SQLException("Missing inserted Foundation identity");
                }
                results.set(ins.index(), new Applied(localId, ins.present()));
            }
        }
        return results;
    }

    private void executeUpdateChunk(Connection c, List<PendingUpdate> chunk) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(updateSql)) {
            for (PendingUpdate upd : chunk) {
                int idx = 1;
                for (String column : writeColumns) {
                    s.setObject(idx++, upd.values().get(column));
                }
                s.setLong(idx, upd.localId());
                s.addBatch();
            }
            verifyUpdateCounts(s.executeBatch());
        } catch (java.sql.BatchUpdateException batchFailure) {
            PendingUpdate failed = chunk.get(firstFailedIndex(batchFailure.getUpdateCounts(), chunk.size()));
            updateRow(c, failed.localId(), failed.values());
            throw batchFailure;
        }
    }

    private void executeInsertChunk(Connection c, long source, List<PendingInsert> chunk) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(batchInsertSql)) {
            for (PendingInsert ins : chunk) {
                int idx = 1;
                for (String column : writeColumns) {
                    s.setObject(idx++, ins.values().get(column));
                }
                s.setLong(idx++, source);
                s.setString(idx, ins.sourceId());
                s.addBatch();
            }
            s.executeBatch();
        } catch (java.sql.BatchUpdateException batchFailure) {
            PendingInsert failed = chunk.get(firstFailedIndex(batchFailure.getUpdateCounts(), chunk.size()));
            insertRow(c, source, failed.sourceId(), failed.values());
            throw batchFailure;
        }
    }

    private static int firstFailedIndex(int[] counts, int size) {
        if (counts == null) {
            return 0;
        }
        for (int i = 0; i < counts.length && i < size; i++) {
            if (counts[i] == java.sql.Statement.EXECUTE_FAILED) {
                return i;
            }
        }
        return counts.length < size ? counts.length : 0;
    }

    private Applied applyChangeInternal(
            Connection c, long source, JsonNode item, boolean parentsVerifiedInTx) throws SQLException {
        long numericSourceId = CtSchema.number(item.path("source_id"));
        String sourceId = Long.toString(numericSourceId);
        if ("delete".equals(item.path("operation").asText())) {
            Long local = findId(c, spec.target(), source, sourceId, true);
            if (local != null) {
                markAbsent(c, source, numericSourceId);
            }
            return local == null ? null : new Applied(local, false);
        }

        ExistingRow existing = findExistingRow(c, source, sourceId);
        Map<String, Object> incomingValues = buildIncomingValues(c, source, sourceId, item.path("data"), parentsVerifiedInTx);

        long localId;
        if (existing == null) {
            localId = insertRow(c, source, sourceId, incomingValues);
        } else {
            localId = existing.id();
            if (hasEffectiveChange(existing.values(), incomingValues)) {
                updateRow(c, localId, incomingValues);
            }
        }
        return new Applied(localId, (Boolean) incomingValues.get("dang_hien_dien_nguon"));
    }

    @Override
    public void markAbsent(Connection c, long source, long id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(markAbsentSql)) {
            s.setLong(1, source);
            s.setString(2, Long.toString(id));
            s.executeUpdate();
        }
    }

    static boolean valuesEqual(Object existing, Object incoming) {
        if (existing == null && incoming == null) {
            return true;
        }
        if (existing == null || incoming == null) {
            return false;
        }
        if (existing instanceof OffsetDateTime left && incoming instanceof OffsetDateTime right) {
            return left.isEqual(right);
        }
        if (existing instanceof Boolean || incoming instanceof Boolean) {
            Boolean left = toBooleanOrNull(existing);
            Boolean right = toBooleanOrNull(incoming);
            return left != null && left.equals(right);
        }
        if (existing instanceof BigDecimal || incoming instanceof BigDecimal) {
            BigDecimal left = toBigDecimalOrNull(existing);
            BigDecimal right = toBigDecimalOrNull(incoming);
            return left != null && right != null && left.compareTo(right) == 0;
        }
        if (existing instanceof Date || existing instanceof LocalDate
                || incoming instanceof Date || incoming instanceof LocalDate) {
            LocalDate left = toLocalDateOrNull(existing);
            LocalDate right = toLocalDateOrNull(incoming);
            return left != null && left.equals(right);
        }
        if (isIntegralNumber(existing) && isIntegralNumber(incoming)) {
            return ((Number) existing).longValue() == ((Number) incoming).longValue();
        }
        return existing.equals(incoming);
    }

    private Map<String, Object> buildIncomingValues(
            Connection c, long source, String sourceId, JsonNode data, boolean parentsVerifiedInTx)
            throws SQLException {
        return buildIncomingValues(c, source, sourceId, data, parentsVerifiedInTx, null);
    }

    private Map<String, Object> buildIncomingValues(
            Connection c,
            long source,
            String sourceId,
            JsonNode data,
            boolean parentsVerifiedInTx,
            Map<String, Map<String, Long>> parentIdCache) throws SQLException {
        var values = new LinkedHashMap<String, Object>(writeColumns.size());
        var canonical = JsonNodeFactory.instance.objectNode();
        boolean needsReference = false;

        for (var field : spec.fields()) {
            if ("source_id".equals(field.json())) {
                continue;
            }
            JsonNode node = data.get(field.json());
            if (node == null) {
                throw new IllegalArgumentException("Missing source field: " + field.json());
            }
            if (!field.nullable() && node.isNull()) {
                throw new IllegalArgumentException("Null required source field: " + field.json());
            }
            canonical.set(field.json(), node);
            Object resolved = resolveFieldValue(c, source, field, node, parentsVerifiedInTx, parentIdCache);
            if (!node.isNull() && field.ref() != null && !RESOLVED_TEXT_REFS.contains(field.ref())) {
                needsReference = true;
            }
            values.put(field.target(), resolved);
            if (field.raw() != null) {
                values.put(field.raw(), node.isNull() ? null : node.asText());
            }
        }

        values.putIfAbsent("dang_hien_dien_nguon", Boolean.TRUE);
        values.put("sha256_ban_ghi_nguon", DurableSyncStore.hash(sourceId + "\n" + canonical));
        values.put("phien_ban_anh_xa", mappingVersion);
        values.put("trang_thai_chuan_hoa", needsReference ? "needs_reference_verification" : "normalized");
        values.put("loi_chuan_hoa", needsReference ? "Raw REF retained; no inferred local FK" : null);
        return values;
    }

    private Object resolveFieldValue(
            Connection c,
            long source,
            SyncResourceRegistry.Field field,
            JsonNode node,
            boolean parentsVerifiedInTx,
            Map<String, Map<String, Long>> parentIdCache) throws SQLException {
        if (node.isNull()) {
            return null;
        }
        if (field.parent() != null) {
            if (!parentsVerifiedInTx) {
                requireSameEpoch(c, source, field.parent());
            }
            Long parentId;
            if (parentIdCache != null) {
                String key = Long.toString(CtSchema.number(node));
                parentId = parentIdCache.getOrDefault(field.parent(), Map.of()).get(key);
            } else {
                parentId = resolveParentId(c, source, field, node);
            }
            if (parentId == null) {
                throw new IllegalStateException("FK_MAPPING_REQUIRED: " + field.json());
            }
            return parentId;
        }
        Object converted = convert(node, field.localType());
        if (field.localType().startsWith("varchar(")) {
            verifyVarcharRoundTrip(c, field.localType(), converted.toString());
        }
        return converted;
    }

    private Long resolveParentId(
            Connection c, long source, SyncResourceRegistry.Field field, JsonNode node) throws SQLException {
        if ("semester_code".equals(field.ref())) {
            return findSemesterCode(c, source, node.asText());
        }
        if ("student_record_code".equals(field.ref())) {
            return findStudentRecordCode(c, source, node.asText());
        }
        // A verified CT identity survives withdrawal. Current-use queries enforce presence separately.
        return findId(c, field.parent(), source, Long.toString(CtSchema.number(node)), false);
    }

    private ExistingRow findExistingRow(Connection c, long source, String sourceId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(selectExistingSql)) {
            s.setLong(1, source);
            s.setString(2, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                long id = r.getLong(1);
                var existing = new LinkedHashMap<String, Object>(comparedColumns.size());
                for (int i = 0; i < comparedColumns.size(); i++) {
                    String column = comparedColumns.get(i);
                    existing.put(column, datetimeOffsetColumns.contains(column)
                            ? r.getObject(i + 2, OffsetDateTime.class) : r.getObject(i + 2));
                }
                if (r.next()) {
                    throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                }
                return new ExistingRow(id, existing);
            }
        }
    }

    private boolean hasEffectiveChange(Map<String, Object> existing, Map<String, Object> incoming) {
        for (String column : comparedColumns) {
            if (!valuesEqual(existing.get(column), incoming.get(column))) {
                return true;
            }
        }
        return false;
    }

    private void updateRow(Connection c, long localId, Map<String, Object> values) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(updateSql)) {
            int i = 1;
            for (String column : writeColumns) {
                s.setObject(i++, values.get(column));
            }
            s.setLong(i, localId);
            if (s.executeUpdate() != 1) {
                throw new SQLException("Foundation identity changed");
            }
        }
    }

    private Long insertRow(Connection c, long source, String sourceId, Map<String, Object> values) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(insertSql)) {
            int i = 1;
            for (String column : writeColumns) {
                s.setObject(i++, values.get(column));
            }
            s.setLong(i++, source);
            s.setString(i, sourceId);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    private static Long findSemesterCode(Connection c, long source, String code) throws SQLException {
        if (!code.matches("[0-9]{2}(10|20|21)")) {
            throw new IllegalArgumentException("Exact semester code required");
        }
        String sql = "SELECT id FROM dbo.hoc_ky WITH(HOLDLOCK)"
                + " WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, source);
            s.setString(2, code);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                long id = r.getLong(1);
                if (r.next()) {
                    throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                }
                return id;
            }
        }
    }

    private static Long findStudentRecordCode(Connection c, long source, String code) throws SQLException {
        String sql = "SELECT id FROM dbo.sinh_vien WITH(HOLDLOCK)"
                + " WHERE he_thong_nguon_id=? AND ma_ho_so_nguon=? AND dang_hien_dien_nguon=1";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, source);
            s.setString(2, code);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                long id = r.getLong(1);
                if (r.next()) {
                    throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                }
                return id;
            }
        }
    }

    private Map<String, ExistingRow> findExistingRowsBatch(Connection c, long source, List<String> sourceIds)
            throws SQLException {
        var result = new java.util.HashMap<String, ExistingRow>(sourceIds.size() * 2);
        try (PreparedStatement s = c.prepareStatement(selectExistingBatchSql)) {
            s.setLong(1, source);
            s.setNString(2, toJsonStringArray(sourceIds));
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String extId = r.getString(1);
                    long id = r.getLong(2);
                    var existing = new LinkedHashMap<String, Object>(comparedColumns.size());
                    for (int i = 0; i < comparedColumns.size(); i++) {
                        String column = comparedColumns.get(i);
                        existing.put(column, datetimeOffsetColumns.contains(column)
                                ? r.getObject(i + 3, OffsetDateTime.class) : r.getObject(i + 3));
                    }
                    if (result.put(extId, new ExistingRow(id, existing)) != null) {
                        throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                    }
                }
            }
        }
        return result;
    }

    private Map<String, Map<String, Long>> findParentIdsBatch(
            Connection c, long source, List<JsonNode> items) throws SQLException {
        var needed = new LinkedHashMap<String, Set<String>>();
        for (JsonNode item : items) {
            if ("delete".equals(item.path("operation").asText())) {
                continue;
            }
            JsonNode data = item.path("data");
            for (var field : spec.fields()) {
                if (field.parent() == null || "source_id".equals(field.json())) {
                    continue;
                }
                JsonNode node = data.get(field.json());
                if (node != null && !node.isNull()) {
                    try {
                        needed.computeIfAbsent(field.parent(), k -> new java.util.LinkedHashSet<>())
                                .add(Long.toString(CtSchema.number(node)));
                    } catch (RuntimeException ignored) {
                        // Defer malformed field failure to canonical per-row validation in buildIncomingValues.
                    }
                }
            }
        }
        if (needed.isEmpty()) {
            return Map.of();
        }
        var resolved = new LinkedHashMap<String, Map<String, Long>>(needed.size());
        for (var entry : needed.entrySet()) {
            String parentTable = entry.getKey();
            String sql = "SELECT [ma_dinh_danh_ben_ngoai],id FROM dbo.[" + parentTable
                    + "] WHERE he_thong_nguon_id=? AND he_thong_nguon_id IS NOT NULL"
                    + " AND [ma_dinh_danh_ben_ngoai] IS NOT NULL"
                    + " AND [ma_dinh_danh_ben_ngoai] IN (SELECT [id] FROM OPENJSON(?) WITH ([id] nvarchar(128) '$'))";
            var map = new java.util.HashMap<String, Long>(entry.getValue().size() * 2);
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setLong(1, source);
                s.setNString(2, toJsonStringArray(entry.getValue()));
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        String extId = r.getString(1);
                        long id = r.getLong(2);
                        if (map.put(extId, id) != null) {
                            throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                        }
                    }
                }
            }
            resolved.put(parentTable, map);
        }
        return resolved;
    }

    private static void verifyUpdateCounts(int[] counts) throws SQLException {
        for (int count : counts) {
            if (count == 0) {
                throw new SQLException("Foundation identity changed");
            }
        }
    }

    private static String toJsonStringArray(java.util.Collection<String> values) {
        var array = JsonNodeFactory.instance.arrayNode();
        for (String value : values) {
            array.add(value);
        }
        return array.toString();
    }

    static boolean isPrintableAscii(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch > 0x7E) {
                return false;
            }
        }
        return true;
    }

    private static void verifyVarcharRoundTrip(Connection c, String type, String value) throws SQLException {
        if (isPrintableAscii(value)) {
            return;
        }
        try (PreparedStatement s = c.prepareStatement("SELECT CONVERT(nvarchar(max),CONVERT(" + type + ",?))")) {
            s.setNString(1, value);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !value.equals(r.getString(1))) {
                    throw new IllegalArgumentException("Source text cannot be stored losslessly in local varchar");
                }
            }
        }
    }

    private static Object convert(JsonNode value, String type) {
        if (type.equals("bit")) {
            if (!value.isBoolean()) {
                throw new IllegalArgumentException("Boolean expected");
            }
            return value.booleanValue();
        }
        if (type.equals("datetimeoffset(7)")) {
            if (!value.isTextual()) {
                throw new IllegalArgumentException("Timestamp string expected");
            }
            return OffsetDateTime.parse(value.textValue());
        }
        if (type.startsWith("decimal")) {
            BigDecimal number = new BigDecimal(value.asText());
            if (number.scale() > 10 || number.precision() - number.scale() > 18) {
                throw new IllegalArgumentException("Decimal outside baseline; no rounding allowed");
            }
            return number;
        }
        if ("date".equals(type)) {
            return Date.valueOf(LocalDate.parse(value.asText()));
        }
        if ("bigint".equals(type)) {
            return CtSchema.number(value);
        }
        if ("int".equals(type)) {
            return Integer.valueOf(value.asText());
        }
        if ("smallint".equals(type)) {
            return Short.valueOf(value.asText());
        }
        if (type.startsWith("nvarchar(") || type.startsWith("varchar(")) {
            String text = value.asText();
            String limit = type.substring(type.indexOf('(') + 1, type.length() - 1);
            if (!"max".equals(limit) && text.length() > Integer.parseInt(limit)) {
                throw new IllegalArgumentException("Source exceeds local string capacity; no truncation allowed");
            }
            return text;
        }
        throw new IllegalArgumentException("Unsupported pinned local type");
    }

    private static Long findId(
            Connection c, String table, long source, String id, boolean lock) throws SQLException {
        String sql = "SELECT id FROM dbo.[" + table + "]"
                + (lock ? " WITH(UPDLOCK,HOLDLOCK)" : "")
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, source);
            s.setString(2, id);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                long result = r.getLong(1);
                if (r.next()) {
                    throw new IllegalStateException("AMBIGUOUS_SOURCE_MAPPING");
                }
                return result;
            }
        }
    }

    private void requireSameEpoch(Connection c, long source, String parent) throws SQLException {
        String parentResource = SyncResourceRegistry.byTargetTable(parent).resource();
        String current = null;
        String parentEpoch = null;
        String currentSql = "SELECT r.source_epoch FROM dbo.dong_bo_luot r"
                + " JOIN dbo.dong_bo_trang_thai t ON t.he_thong_nguon_id=r.he_thong_nguon_id"
                + " AND t.tai_nguyen=r.tai_nguyen AND t.the_he=r.the_he AND t.chu_so_huu=r.chu_so_huu"
                + " WHERE r.he_thong_nguon_id=? AND r.tai_nguyen=? AND r.trang_thai='RUNNING'";
        try (PreparedStatement s = c.prepareStatement(currentSql)) {
            s.setLong(1, source);
            s.setString(2, resource());
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    current = r.getString(1);
                }
                if (r.next()) {
                    throw new IllegalStateException("Ambiguous active export");
                }
            }
        }
        boolean parentDirty = false;
        String parentSql = "SELECT source_epoch, ct_version, dang_ghi_do FROM dbo.dong_bo_trang_thai"
                + " WHERE he_thong_nguon_id=? AND tai_nguyen=?";
        try (PreparedStatement s = c.prepareStatement(parentSql)) {
            s.setLong(1, source);
            s.setString(2, parentResource);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    String epochRaw = r.getString(1);
                    Object ctVersion = r.getObject(2);
                    parentDirty = r.getBoolean(3);
                    if (epochRaw != null && ctVersion != null) {
                        parentEpoch = epochRaw;
                    }
                }
            }
        }
        if (current == null || parentEpoch == null || parentDirty || !current.equalsIgnoreCase(parentEpoch)) {
            throw new IllegalStateException("FK_MAPPING_REQUIRED: parent dirty/checkpoint/epoch");
        }
    }

    private static String defaultMappingVersion(String resource) {
        return switch (resource) {
            case "programs" -> PROGRAMS_MAPPING_VERSION;
            case "tuition-payments" -> TUITION_MAPPING_VERSION;
            default -> DEFAULT_CT26_MAPPING_VERSION;
        };
    }

    private static void validateSpecIdentifiers(SyncResourceRegistry.ResourceSpec spec) {
        SyncResourceRegistry.identifier(spec.target());
        for (var field : spec.fields()) {
            SyncResourceRegistry.identifier(field.target());
            if (field.raw() != null) {
                SyncResourceRegistry.identifier(field.raw());
            }
            if (field.parent() != null) {
                SyncResourceRegistry.identifier(field.parent());
            }
        }
    }

    private static List<String> buildComparedColumns(SyncResourceRegistry.ResourceSpec spec) {
        var columns = new java.util.LinkedHashSet<String>();
        for (var field : spec.fields()) {
            if (!"source_id".equals(field.json())) {
                columns.add(field.target());
                if (field.raw() != null) {
                    columns.add(field.raw());
                }
            }
        }
        columns.add("dang_hien_dien_nguon");
        columns.add("trang_thai_chuan_hoa");
        columns.add("loi_chuan_hoa");
        return List.copyOf(columns);
    }

    private static List<String> buildWriteColumns(List<String> comparedColumns) {
        var columns = new ArrayList<>(comparedColumns);
        columns.add("sha256_ban_ghi_nguon");
        columns.add("phien_ban_anh_xa");
        return List.copyOf(columns);
    }

    private static String buildSelectExistingSql(String target, List<String> comparedColumns) {
        String selectCols = String.join(",", comparedColumns.stream().map(col -> "[" + col + "]").toList());
        return "SELECT id," + selectCols + " FROM dbo.[" + target
                + "] WITH(UPDLOCK,HOLDLOCK) WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?";
    }

    private static String buildSelectExistingBatchSql(String target, List<String> comparedColumns) {
        String selectCols = String.join(",", comparedColumns.stream().map(col -> "[" + col + "]").toList());
        return "SELECT [ma_dinh_danh_ben_ngoai],id," + selectCols + " FROM dbo.[" + target
                + "] WITH(UPDLOCK,HOLDLOCK) WHERE he_thong_nguon_id=? AND he_thong_nguon_id IS NOT NULL"
                + " AND [ma_dinh_danh_ben_ngoai] IS NOT NULL"
                + " AND [ma_dinh_danh_ben_ngoai] IN (SELECT [id] FROM OPENJSON(?) WITH ([id] nvarchar(128) '$'))";
    }

    private static String buildUpdateSql(String target, List<String> writeColumns) {
        String assignments = String.join(",", writeColumns.stream().map(col -> "[" + col + "]=?").toList());
        return "UPDATE dbo.[" + target + "] SET " + assignments
                + ",thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME() WHERE id=?";
    }

    private static String buildInsertSql(String target, List<String> writeColumns, boolean outputInsertedId) {
        var allCols = new ArrayList<>(writeColumns);
        allCols.add("he_thong_nguon_id");
        allCols.add("ma_dinh_danh_ben_ngoai");
        String columnSql = String.join(",", allCols.stream().map(col -> "[" + col + "]").toList());
        String placeholders = String.join(",", Collections.nCopies(allCols.size(), "?"));
        return "INSERT dbo.[" + target + "] (" + columnSql
                + ",thoi_diem_tao,thoi_diem_cap_nhat,thoi_diem_dong_bo)"
                + (outputInsertedId ? " OUTPUT INSERTED.id" : "")
                + " VALUES (" + placeholders + ",SYSUTCDATETIME(),SYSUTCDATETIME(),SYSUTCDATETIME())";
    }

    private static String buildMarkAbsentSql(String target) {
        return "UPDATE dbo.[" + target
                + "] SET dang_hien_dien_nguon=0,thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME()"
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?"
                + " AND dang_hien_dien_nguon=1";
    }

    private static Boolean toBooleanOrNull(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (isIntegralNumber(value)) {
            long n = ((Number) value).longValue();
            if (n == 0L) {
                return Boolean.FALSE;
            }
            if (n == 1L) {
                return Boolean.TRUE;
            }
        }
        return null;
    }

    private static BigDecimal toBigDecimalOrNull(Object value) {
        if (value instanceof BigDecimal dec) {
            return dec;
        }
        if (isIntegralNumber(value)) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        return null;
    }

    private static LocalDate toLocalDateOrNull(Object value) {
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return null;
    }

    private static boolean isIntegralNumber(Object value) {
        return value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long;
    }
}
