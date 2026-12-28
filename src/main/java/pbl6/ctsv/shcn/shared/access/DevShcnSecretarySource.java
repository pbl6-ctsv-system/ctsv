package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.springframework.core.env.*;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

/** Explicit DEV fixture, never an inference from a person's job title. Reads changes on every decision. */
public final class DevShcnSecretarySource implements ShcnSecretarySource {
    private static final int MAX_BYTES = 65_536;
    private final boolean enabled;
    private final Path file;
    private final JdbcTemplate jdbc;
    private final FoundationSyncReadPort gate;
    private final ObjectMapper json;
    private final Clock clock;
    private final String sourceCode, issuer;

    private record Entry(long user, long staff, long unit, Instant from, Instant until, boolean active) {
    }

    public DevShcnSecretarySource(JdbcTemplate jdbc, FoundationSyncReadPort gate, ObjectMapper json,
            Environment env, Clock clock) {
        this.jdbc = jdbc;
        this.gate = gate;
        this.clock = clock;
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        enabled = env.getProperty("ctsv.shcn.secretary.dev.enabled", Boolean.class, false);
        sourceCode = env.getProperty("ctsv.shcn.phan-cong-khoa.source-code");
        issuer = env.getProperty("ctsv.auth.issuer");
        if (!enabled) {
            file = null;
            return;
        }
        if (!env.acceptsProfiles(Profiles.of("dev")) || env.acceptsProfiles(Profiles.of("prod", "production"))
                || !"DEV-SIS-SYNC".equals(sourceCode) || !"https://127.0.0.1:8443".equals(issuer))
            throw new IllegalStateException(
                    "Secretary simulation requires the explicit local DEV profile and source");
        String configured = env.getProperty("ctsv.shcn.secretary.dev.assignments-file", "");
        if (configured.isBlank() || !Path.of(configured).isAbsolute())
            throw new IllegalStateException("An absolute secretary DEV assignments file is required");
        file = Path.of(configured).normalize();
    }

    @Override
    public List<Duty> resolve(long userId) {
        if (!enabled)
            return List.of();
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Secretary evidence requires a transaction");
        try {
            var all = read();
            Instant now = clock.instant();
            var selected = all.stream().filter(
                    e -> e.user() == userId && e.active() && !now.isBefore(e.from()) && now.isBefore(e.until()))
                    .toList();
            if (selected.isEmpty())
                return List.of();
            if (selected.size() != 1)
                throw new ShcnParticipantRolePort.Failure();
            var source = gate.acquireVerifiedSnapshotGate(Set.of("staff", "units"));
            Integer owned = jdbc.queryForObject(
                    """
                SELECT CASE WHEN DB_NAME()=N'ctsv_dev'
                  AND EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND SUSER_SNAME(owner_sid)=SUSER_SNAME())
                  AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'
                    AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THEN 1 ELSE 0 END
                """,
                    Integer.class);
            if (!Integer.valueOf(1).equals(owned))
                throw new ShcnParticipantRolePort.Failure();
            var entry = selected.getFirst();
            var rows = jdbc.query(
                    """
                SELECT c.nguoi_dung_id,c.id,f.id,f.ma
                FROM dbo.can_bo c WITH(HOLDLOCK)
                JOIN dbo.he_thong_ngoai h WITH(HOLDLOCK) ON h.id=c.he_thong_nguon_id AND h.ma=? AND h.loai_he_thong=N'SIS' AND h.dang_hoat_dong=1
                JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
                JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=c.he_thong_nguon_id
                  AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
                WHERE c.he_thong_nguon_id=? AND c.nguoi_dung_id=? AND c.id=? AND f.id=?
                  AND c.dang_hien_dien_nguon=1 AND COALESCE(TRIM(c.huu_tri_nguon),N'') IN(N'',N'0')
                  AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0')
                  AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990'
                  AND COALESCE(c.ma_chuc_vu_nguon,N'') NOT LIKE N'%CV1209%'
                  AND EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK)
                    JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
                    WHERE d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=? AND d.thoi_diem_xac_minh IS NOT NULL)
                """,
                    (r, n) -> new Duty(r.getLong(1), r.getLong(2), r.getLong(3), r.getString(4)), sourceCode,
                    source.sourceId(), userId, entry.staff(), entry.unit(), issuer);
            if (rows.size() > 1)
                throw new ShcnParticipantRolePort.Failure();
            if (!rows.isEmpty()) {
                var duty = rows.getFirst();
                if (duty.userId() != userId || duty.staffId() != entry.staff() || duty.unitId() != entry.unit()
                        || duty.facultyCode() == null || duty.facultyCode().isBlank())
                    throw new ShcnParticipantRolePort.Failure();
            }
            return List.copyOf(rows);
        } catch (IOException | IllegalArgumentException | DateTimeException | DataAccessException
                | FoundationSyncReadPort.ReadUnavailable failure) {
            throw new ShcnParticipantRolePort.Failure();
        }
    }

    private List<Entry> read() throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_BYTES)
            throw new IOException();
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length > MAX_BYTES)
            throw new IOException();
        var root = json.readTree(bytes);
        fields(root, Set.of("package", "database", "sourceCode", "assignments"));
        if (!"ctsv.shcn.secretary.dev.v1".equals(root.path("package").asText())
                || !"ctsv_dev".equals(root.path("database").asText())
                || !sourceCode.equals(root.path("sourceCode").asText()))
            throw new IllegalArgumentException();
        var entries = root.get("assignments");
        if (!entries.isArray() || entries.size() > 200)
            throw new IllegalArgumentException();
        var result = new ArrayList<Entry>();
        for (var node : entries) {
            fields(node, Set.of("userId", "staffId", "unitId", "validFrom", "validUntil", "active"));
            if (!node.get("active").isBoolean())
                throw new IllegalArgumentException();
            var entry = new Entry(id(node.get("userId")), id(node.get("staffId")), id(node.get("unitId")),
                    Instant.parse(node.get("validFrom").asText()),
                    Instant.parse(node.get("validUntil").asText()), node.get("active").booleanValue());
            if (!entry.from().isBefore(entry.until()))
                throw new IllegalArgumentException();
            for (var old : result)
                if (old.active() && entry.active() && (old.user() == entry.user() || old.unit() == entry.unit())
                        && old.from().isBefore(entry.until()) && entry.from().isBefore(old.until()))
                    throw new IllegalArgumentException();
            result.add(entry);
        }
        return List.copyOf(result);
    }

    private static long id(JsonNode value) {
        String text = value.asText();
        if (!text.matches("[1-9][0-9]{0,18}"))
            throw new IllegalArgumentException();
        return Long.parseLong(text);
    }

    private static void fields(JsonNode value, Set<String> allowed) {
        if (value == null || !value.isObject() || value.size() != allowed.size())
            throw new IllegalArgumentException();
        value.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name))
                throw new IllegalArgumentException();
        });
        for (String name : allowed)
            if (value.get(name).isNull())
                throw new IllegalArgumentException();
    }
}
