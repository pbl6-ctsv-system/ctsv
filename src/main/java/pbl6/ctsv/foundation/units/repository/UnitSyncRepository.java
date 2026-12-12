package pbl6.ctsv.foundation.units.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.units.dto.UnitChangeDto;
import pbl6.ctsv.foundation.units.mapper.UnitSourceMapper;

/** Only source-owned columns are changed. The caller owns the guarded connection/transaction. */
public class UnitSyncRepository {
    private static final String MAPPING_VERSION = "units-1.0.0-delta-20261111";
    private static final String NOW = "TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')";
    private final UnitSourceMapper mapper;

    public UnitSyncRepository(UnitSourceMapper mapper) {
        this.mapper = mapper;
    }

    private record Existing(
            long id,
            String code,
            String name,
            String department,
            OffsetDateTime updatedAt,
            Boolean sourceActive,
            String archiveStatus,
            String unitClassification) {}

    public void upsertPage(Connection c, long sourceId, List<UnitChangeDto> items) throws SQLException {
        if (c.getAutoCommit()) {
            throw new IllegalStateException("Page writes require an explicit transaction");
        }
        for (var item : items) {
            var unit = mapper.map(item);
            Existing existing = findExisting(c, sourceId, unit.sourceId());
            if (unit.deleted()) {
                if (existing != null && !Boolean.FALSE.equals(existing.sourceActive())) {
                    String sql = "UPDATE dbo.don_vi SET dang_hien_dien_nguon=0,sha256_ban_ghi_nguon=?,"
                            + "thoi_diem_dong_bo=" + NOW + ",thoi_diem_cap_nhat=" + NOW + " WHERE id=?";
                    try (PreparedStatement s = c.prepareStatement(sql)) {
                        s.setString(1, unit.hash());
                        s.setLong(2, existing.id());
                        s.executeUpdate();
                    }
                }
                continue;
            }
            if (existing != null && isUnchanged(existing, unit)) {
                continue;
            }
            String sql = existing == null
                    ? "INSERT dbo.don_vi(ma,ten,ma_bo_phan_nguon,thoi_diem_cap_nhat_nguon,dang_hien_dien_nguon,"
                            + "luu_tru_nguon,is_us_nguon,sha256_ban_ghi_nguon,phien_ban_anh_xa,he_thong_nguon_id,"
                            + "ma_dinh_danh_ben_ngoai,thoi_diem_dong_bo,thoi_diem_tao,thoi_diem_cap_nhat)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,?,?," + NOW + "," + NOW + "," + NOW + ")"
                    : "UPDATE dbo.don_vi SET ma=?,ten=?,ma_bo_phan_nguon=?,thoi_diem_cap_nhat_nguon=?,"
                            + "dang_hien_dien_nguon=?,luu_tru_nguon=?,is_us_nguon=?,sha256_ban_ghi_nguon=?,"
                            + "phien_ban_anh_xa=?,thoi_diem_dong_bo=" + NOW + ",thoi_diem_cap_nhat=" + NOW
                            + " WHERE id=?";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, unit.code());
                s.setString(2, unit.name());
                s.setString(3, unit.department());
                s.setObject(4, unit.updatedAt());
                s.setBoolean(5, unit.active());
                s.setString(6, unit.archiveStatus());
                s.setString(7, unit.unitClassification());
                s.setString(8, unit.hash());
                s.setString(9, MAPPING_VERSION);
                if (existing == null) {
                    s.setLong(10, sourceId);
                    s.setString(11, unit.sourceId());
                } else {
                    s.setLong(10, existing.id());
                }
                s.executeUpdate();
            }
        }
    }

    private static Existing findExisting(Connection c, long sourceId, String externalId) throws SQLException {
        String sql = "SELECT id,ma,ten,ma_bo_phan_nguon,thoi_diem_cap_nhat_nguon,dang_hien_dien_nguon,"
                + "luu_tru_nguon,is_us_nguon FROM dbo.don_vi WITH(UPDLOCK,HOLDLOCK)"
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            s.setString(2, externalId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                return new Existing(
                        r.getLong(1),
                        r.getString(2),
                        r.getString(3),
                        r.getString(4),
                        r.getObject(5, OffsetDateTime.class),
                        (Boolean) r.getObject(6),
                        r.getString(7),
                        r.getString(8));
            }
        }
    }

    private static boolean isUnchanged(Existing existing, UnitSourceMapper.MappedUnit unit) {
        return Objects.equals(existing.code(), unit.code())
                && Objects.equals(existing.name(), unit.name())
                && Objects.equals(existing.department(), unit.department())
                && offsetDateTimesEqual(existing.updatedAt(), unit.updatedAt())
                && Boolean.valueOf(unit.active()).equals(existing.sourceActive())
                && Objects.equals(existing.archiveStatus(), unit.archiveStatus())
                && Objects.equals(existing.unitClassification(), unit.unitClassification());
    }

    private static boolean offsetDateTimesEqual(OffsetDateTime left, OffsetDateTime right) {
        if (left == null && right == null) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return left.isEqual(right);
    }

    public Map<String, Long> mappings(Connection c, long sourceId) throws SQLException {
        Map<String, Long> result = new HashMap<>();
        String sql = "SELECT ma_dinh_danh_ben_ngoai,id FROM dbo.don_vi"
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IS NOT NULL";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    result.put(r.getString(1), r.getLong(2));
                }
            }
        }
        return Map.copyOf(result);
    }

    public Map<String, Long> projectedMappings(Connection c, long sourceId, Set<String> incoming) throws SQLException {
        Map<String, Long> result = new HashMap<>();
        List<String> keys = new ArrayList<>(incoming);
        for (int start = 0; start < keys.size(); start += 500) {
            List<String> part = keys.subList(start, Math.min(start + 500, keys.size()));
            String placeholders = String.join(",", Collections.nCopies(part.size(), "?"));
            String sql = "SELECT ma_dinh_danh_ben_ngoai,id FROM dbo.don_vi"
                    + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IN(" + placeholders + ")";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setLong(1, sourceId);
                for (int i = 0; i < part.size(); i++) {
                    s.setString(i + 2, part.get(i));
                }
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        result.put(r.getString(1), r.getLong(2));
                    }
                }
            }
        }
        return Map.copyOf(result);
    }

    public void requireSource(Connection c, long sourceId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT id FROM dbo.he_thong_ngoai WHERE id=?")) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new IllegalStateException("Configured SIS source is missing");
                }
            }
        }
    }

    public boolean hasMappings(Connection c, long sourceId) throws SQLException {
        String sql = "SELECT TOP(1) id FROM dbo.don_vi"
                + " WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IS NOT NULL";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }

    public record DirtyState(boolean dirty, UUID bootstrapSourceEpoch) {}

    public void progress(Connection c, long runId, int total) throws SQLException {
        progress(c, runId, total, null);
    }

    public void progress(Connection c, long runId, int total, UUID bootstrapSourceEpoch) throws SQLException {
        String sql = "UPDATE dbo.dot_dong_bo SET tong_so_ban_ghi=?,so_ban_ghi_thanh_cong=?,"
                + "bootstrap_source_epoch=COALESCE(bootstrap_source_epoch,?)"
                + " WHERE id=? AND trang_thai=N'running'";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, total);
            s.setInt(2, total);
            if (bootstrapSourceEpoch == null) {
                s.setNull(3, Types.VARCHAR);
            } else {
                s.setObject(3, bootstrapSourceEpoch);
            }
            s.setLong(4, runId);
            s.executeUpdate();
        }
    }

    /**
     * Checks whether {@code units} has an unrecovered partial write after the latest successful run
     * ({@code so_ban_ghi_thanh_cong > 0} ensures a 0-row failed retry never masks a prior dirty run).
     */
    public DirtyState findDirtyBootstrapState(Connection c, long sourceId) throws SQLException {
        long lastSuccessId = 0L;
        String lastSuccessSql = "SELECT TOP(1) id FROM dbo.dot_dong_bo"
                + " WHERE he_thong_nguon_id=? AND loai_doi_tuong=N'units' AND trang_thai=N'success'"
                + " AND con_tro_sau IS NOT NULL ORDER BY id DESC";
        try (PreparedStatement s = c.prepareStatement(lastSuccessSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    lastSuccessId = r.getLong(1);
                }
            }
        }
        String dirtySql = "SELECT TOP(1) bootstrap_source_epoch FROM dbo.dot_dong_bo"
                + " WHERE he_thong_nguon_id=? AND loai_doi_tuong=N'units' AND id>?"
                + " AND trang_thai IN (N'running', N'failed', N'interrupted') AND so_ban_ghi_thanh_cong > 0"
                + " ORDER BY id DESC";
        try (PreparedStatement s = c.prepareStatement(dirtySql)) {
            s.setLong(1, sourceId);
            s.setLong(2, lastSuccessId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return new DirtyState(false, null);
                }
                String rawEpoch = r.getString(1);
                return new DirtyState(true, rawEpoch == null ? null : UUID.fromString(rawEpoch));
            }
        }
    }

    public String checkpoint(Connection c, long sourceId) throws SQLException {
        String sql = "SELECT TOP(1) con_tro_sau FROM dbo.dot_dong_bo"
                + " WHERE he_thong_nguon_id=? AND loai_doi_tuong=N'units' AND trang_thai=N'success'"
                + " AND con_tro_sau IS NOT NULL ORDER BY thoi_diem_ket_thuc DESC,id DESC";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getString(1) : null;
            }
        }
    }

    public void interruptOldRuns(Connection c, long sourceId) throws SQLException {
        String sql = "UPDATE dbo.dot_dong_bo SET trang_thai=N'interrupted',thoi_diem_ket_thuc=" + NOW
                + ",noi_dung_loi=N'Interrupted; replay from last successful checkpoint'"
                + " WHERE he_thong_nguon_id=? AND loai_doi_tuong=N'units' AND trang_thai=N'running'";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            s.executeUpdate();
        }
    }

    public long startRun(Connection c, long sourceId, String mode, String lower) throws SQLException {
        String sql = "INSERT dbo.dot_dong_bo(he_thong_nguon_id,loai_doi_tuong,che_do_dong_bo,con_tro_truoc,"
                + "trang_thai,tong_so_ban_ghi,so_ban_ghi_thanh_cong,so_ban_ghi_loi,thoi_diem_bat_dau)"
                + " VALUES(?,N'units',?,?,N'running',0,0,0," + NOW + "); SELECT CAST(SCOPE_IDENTITY() AS bigint);";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            s.setString(2, mode);
            s.setString(3, lower);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    public void prepareSeen(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS #foundation_units_seen;"
                    + " CREATE TABLE #foundation_units_seen("
                    + "source_id nvarchar(128) COLLATE DATABASE_DEFAULT NOT NULL PRIMARY KEY);");
        }
    }

    public void addSeen(Connection c, List<UnitChangeDto> items) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT #foundation_units_seen(source_id) VALUES(?)")) {
            for (var row : items) {
                s.setString(1, row.sourceId());
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    public void reconcileMissing(Connection c, long sourceId) throws SQLException {
        String sql = "UPDATE d SET dang_hien_dien_nguon=0,thoi_diem_dong_bo=" + NOW + ",thoi_diem_cap_nhat=" + NOW
                + " FROM dbo.don_vi d WHERE d.he_thong_nguon_id=? AND d.ma_dinh_danh_ben_ngoai IS NOT NULL"
                + " AND NOT EXISTS(SELECT 1 FROM #foundation_units_seen v WHERE v.source_id=d.ma_dinh_danh_ben_ngoai)"
                + " AND d.dang_hien_dien_nguon<>0";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            s.executeUpdate();
        }
    }

    public void completeRun(Connection c, long runId, String upper, String asOf, int total) throws SQLException {
        String sql = "UPDATE dbo.dot_dong_bo SET con_tro_sau=?,du_lieu_nguon_tinh_den=?,trang_thai=N'success',"
                + "tong_so_ban_ghi=?,so_ban_ghi_thanh_cong=?,so_ban_ghi_loi=0,thoi_diem_ket_thuc=" + NOW
                + ",noi_dung_loi=NULL WHERE id=? AND trang_thai=N'running'";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, upper);
            s.setObject(2, OffsetDateTime.parse(asOf));
            s.setInt(3, total);
            s.setInt(4, total);
            s.setLong(5, runId);
            if (s.executeUpdate() != 1) {
                throw new IllegalStateException("Sync run is no longer writable");
            }
        }
    }

    public void failRun(Connection c, long runId, String code) throws SQLException {
        String sql = "UPDATE dbo.dot_dong_bo SET trang_thai=N'failed',noi_dung_loi=?,so_ban_ghi_loi=1,"
                + "thoi_diem_ket_thuc=" + NOW + " WHERE id=? AND trang_thai=N'running'";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, code);
            s.setLong(2, runId);
            s.executeUpdate();
        }
    }
}
