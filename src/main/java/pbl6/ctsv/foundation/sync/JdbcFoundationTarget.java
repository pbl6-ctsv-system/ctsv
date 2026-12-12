package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.units.service.UnitSyncService;

/**
 * Owned Foundation columns only; verified semester/process/history and local profile columns are untouched.
 * Skips redundant UPDATE statements so unchanged replays preserve {@code thoi_diem_dong_bo} and consumer fingerprints.
 */
public final class JdbcFoundationTarget implements SyncTarget {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DEFAULT_CT26_MAPPING_VERSION = "ct26-0.1.0";
    private static final String PROGRAMS_MAPPING_VERSION = "ct26-programs-national-major-1";
    private static final String TUITION_MAPPING_VERSION = "hocphi-4cot-1";
    private static final Set<String> RESOLVED_TEXT_REFS = Set.of("semester_code", "student_record_code");

    private final FoundationResourceCatalog.Resource spec;
    private final String mappingVersion;
    private final List<String> comparedColumns;
    private final List<String> writeColumns;
    private final String selectExistingSql;
    private final String updateSql;
    private final String insertSql;
    private final String markAbsentSql;

    private record ExistingRow(long id, Map<String, Object> values) {}

    public JdbcFoundationTarget(String resource) {
        this(FoundationResourceCatalog.resource(resource));
    }

    JdbcFoundationTarget(FoundationResourceCatalog.Resource spec) {
        this(spec, defaultMappingVersion(spec.resource()));
    }

    JdbcFoundationTarget(FoundationResourceCatalog.Resource spec, String mappingVersion) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.mappingVersion = Objects.requireNonNull(mappingVersion, "mappingVersion");
        validateSpecIdentifiers(spec);
        this.comparedColumns = buildComparedColumns(spec);
        this.writeColumns = buildWriteColumns(spec);
        this.selectExistingSql = buildSelectExistingSql(spec.target(), comparedColumns);
        this.updateSql = buildUpdateSql(spec.target(), writeColumns);
        this.insertSql = buildInsertSql(spec.target(), writeColumns);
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
    public Long apply(Connection c, long source, JsonNode item) throws SQLException {
        long numericSourceId = CtSchema.number(item.path("source_id"));
        String sourceId = Long.toString(numericSourceId);
        if ("delete".equals(item.path("operation").asText())) {
            Long local = findId(c, spec.target(), source, sourceId, false, true);
            if (local != null) {
                markAbsent(c, source, numericSourceId);
            }
            return local;
        }

        ExistingRow existing = findExistingRow(c, source, sourceId);
        Map<String, Object> incomingValues = buildIncomingValues(c, source, sourceId, item.path("data"));

        if (existing != null) {
            if (!hasEffectiveChange(existing.values(), incomingValues)) {
                return existing.id();
            }
            updateRow(c, existing.id(), incomingValues);
            return existing.id();
        }
        return insertRow(c, source, sourceId, incomingValues);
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
            Connection c, long source, String sourceId, JsonNode data) throws SQLException {
        var values = new LinkedHashMap<String, Object>(writeColumns.size());
        var canonical = JSON.createObjectNode();
        boolean needsReference = false;

        for (var field : spec.fields()) {
            if ("source_id".equals(field.json())) {
                continue;
            }
            JsonNode node = data.get(field.json());
            if (node == null) {
                throw new IllegalArgumentException("Missing source field: " + field.json());
            }
            canonical.set(field.json(), node);
            Object resolved = resolveFieldValue(c, source, field, node);
            if (!node.isNull() && field.ref() != null && !RESOLVED_TEXT_REFS.contains(field.ref())) {
                needsReference = true;
            }
            values.put(field.target(), resolved);
            if (field.raw() != null) {
                values.put(field.raw(), node.isNull() ? null : node.asText());
            }
        }

        values.put("dang_hien_dien_nguon", Boolean.TRUE);
        values.put("sha256_ban_ghi_nguon", hash(sourceId + "\n" + canonical));
        values.put("phien_ban_anh_xa", mappingVersion);
        values.put("trang_thai_chuan_hoa", needsReference ? "needs_reference_verification" : "normalized");
        values.put("loi_chuan_hoa", needsReference ? "Raw REF retained; no inferred local FK" : null);
        return values;
    }

    private Object resolveFieldValue(
            Connection c, long source, FoundationResourceCatalog.Field field, JsonNode node) throws SQLException {
        if (node.isNull()) {
            return null;
        }
        if (field.parent() != null) {
            requireSameEpoch(c, source, field.parent());
            Long parentId = resolveParentId(c, source, field, node);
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
            Connection c, long source, FoundationResourceCatalog.Field field, JsonNode node) throws SQLException {
        if ("semester_code".equals(field.ref())) {
            return findSemesterCode(c, source, node.asText());
        }
        if ("student_record_code".equals(field.ref())) {
            return findStudentRecordCode(c, source, node.asText());
        }
        return findId(c, field.parent(), source, Long.toString(CtSchema.number(node)), true, false);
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
                    existing.put(comparedColumns.get(i), r.getObject(i + 2));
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

    private static void verifyVarcharRoundTrip(Connection c, String type, String value) throws SQLException {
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
            Connection c, String table, long source, String id, boolean present, boolean lock) throws SQLException {
        String sql = "SELECT id FROM dbo.[" + table + "]"
                + (lock ? " WITH(UPDLOCK,HOLDLOCK)" : "")
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?"
                + (present ? " AND dang_hien_dien_nguon=1" : "");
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
        String parentResource = "don_vi".equals(parent)
                ? "units"
                : FoundationResourceCatalog.all().stream()
                        .filter(r -> r.target().equals(parent))
                        .findFirst()
                        .orElseThrow()
                        .resource();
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
        if ("units".equals(parentResource)) {
            String unitsSql = """
                    SELECT s.con_tro_sau,
                           CASE WHEN EXISTS (
                               SELECT 1 FROM dbo.dot_dong_bo d
                               WHERE d.he_thong_nguon_id = ? AND d.loai_doi_tuong = N'units'
                                 AND d.id > s.id
                                 AND d.trang_thai IN (N'running', N'failed', N'interrupted')
                                 AND d.so_ban_ghi_thanh_cong > 0
                           ) THEN 1 ELSE 0 END
                    FROM (
                        SELECT TOP (1) id, con_tro_sau
                        FROM dbo.dot_dong_bo
                        WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units'
                          AND trang_thai = N'success' AND con_tro_sau IS NOT NULL
                        ORDER BY id DESC
                    ) s
                    """;
            try (PreparedStatement s = c.prepareStatement(unitsSql)) {
                s.setLong(1, source);
                s.setLong(2, source);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        parentEpoch = UnitSyncService.Checkpoint.parse(r.getString(1)).epoch().toString();
                        parentDirty = r.getInt(2) == 1;
                    }
                }
            }
        } else {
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
        }
        if (current == null || parentEpoch == null || parentDirty || !current.equalsIgnoreCase(parentEpoch)) {
            throw new IllegalStateException("FK_MAPPING_REQUIRED: parent dirty/checkpoint/epoch");
        }
    }

    private static String defaultMappingVersion(String resource) {
        return "tuition-payments".equals(resource) ? TUITION_MAPPING_VERSION : "programs".equals(resource) ? PROGRAMS_MAPPING_VERSION : DEFAULT_CT26_MAPPING_VERSION;
    }

    private static void validateSpecIdentifiers(FoundationResourceCatalog.Resource spec) {
        FoundationResourceCatalog.identifier(spec.target());
        for (var field : spec.fields()) {
            FoundationResourceCatalog.identifier(field.target());
            if (field.raw() != null) {
                FoundationResourceCatalog.identifier(field.raw());
            }
            if (field.parent() != null) {
                FoundationResourceCatalog.identifier(field.parent());
            }
        }
    }

    private static List<String> buildComparedColumns(FoundationResourceCatalog.Resource spec) {
        var columns = new ArrayList<String>();
        for (var field : spec.fields()) {
            if ("source_id".equals(field.json())) {
                continue;
            }
            columns.add(field.target());
            if (field.raw() != null) {
                columns.add(field.raw());
            }
        }
        columns.add("dang_hien_dien_nguon");
        columns.add("trang_thai_chuan_hoa");
        columns.add("loi_chuan_hoa");
        return List.copyOf(columns);
    }

    private static List<String> buildWriteColumns(FoundationResourceCatalog.Resource spec) {
        var columns = new ArrayList<String>();
        for (var field : spec.fields()) {
            if ("source_id".equals(field.json())) {
                continue;
            }
            columns.add(field.target());
            if (field.raw() != null) {
                columns.add(field.raw());
            }
        }
        columns.add("dang_hien_dien_nguon");
        columns.add("sha256_ban_ghi_nguon");
        columns.add("phien_ban_anh_xa");
        columns.add("trang_thai_chuan_hoa");
        columns.add("loi_chuan_hoa");
        return List.copyOf(columns);
    }

    private static String buildSelectExistingSql(String target, List<String> comparedColumns) {
        String selectCols = String.join(",", comparedColumns.stream().map(col -> "[" + col + "]").toList());
        return "SELECT id," + selectCols + " FROM dbo.[" + target
                + "] WITH(UPDLOCK,HOLDLOCK) WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?";
    }

    private static String buildUpdateSql(String target, List<String> writeColumns) {
        String assignments = String.join(",", writeColumns.stream().map(col -> "[" + col + "]=?").toList());
        return "UPDATE dbo.[" + target + "] SET " + assignments
                + ",thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME() WHERE id=?";
    }

    private static String buildInsertSql(String target, List<String> writeColumns) {
        var allCols = new ArrayList<>(writeColumns);
        allCols.add("he_thong_nguon_id");
        allCols.add("ma_dinh_danh_ben_ngoai");
        String columnSql = String.join(",", allCols.stream().map(col -> "[" + col + "]").toList());
        String placeholders = String.join(",", Collections.nCopies(allCols.size(), "?"));
        return "INSERT dbo.[" + target + "] (" + columnSql
                + ",thoi_diem_tao,thoi_diem_cap_nhat,thoi_diem_dong_bo) OUTPUT INSERTED.id VALUES ("
                + placeholders + ",SYSUTCDATETIME(),SYSUTCDATETIME(),SYSUTCDATETIME())";
    }

    private static String buildMarkAbsentSql(String target) {
        return "UPDATE dbo.[" + target
                + "] SET dang_hien_dien_nguon=0,thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME()"
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?"
                + " AND (dang_hien_dien_nguon IS NULL OR dang_hien_dien_nguon<>0)";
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

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
