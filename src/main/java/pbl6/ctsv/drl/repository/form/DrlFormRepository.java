package pbl6.ctsv.drl.repository.form;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Criterion;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Group;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Item;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Page;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Receipt;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Projections of sealed forms and writes in the transaction owned by DrlFormService. */
public final class DrlFormRepository {
    public record Command(long actor, Long baseId, UUID key) {
        int kind() {
            return baseId == null ? 0 : 1;
        }
    }

    public record Saved(byte[] fingerprint, Receipt receipt) {}

    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlFormRepository(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    public Page list(int page, int size, String formCode, String keyword) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid form page");
        }
        long offset = (long) page * size;
        // Keep a count row even when the offset is beyond the last matching version.
        return jdbc.query("""
                WITH matching AS (
                    SELECT m.ID, m.MaBieuMau, m.SoPhienBan, m.PhienBanGocID,
                           base.SoPhienBan AS PhienBanGocSo, m.TenBieuMau, m.DiemToiDa
                    FROM dbo.RLBieuMau m
                    LEFT JOIN dbo.RLBieuMau base ON base.ID = m.PhienBanGocID
                    WHERE m.DaNiemPhong = 1 AND (CAST(? AS nvarchar(64)) IS NULL OR m.MaBieuMau = ?)
                      AND (CAST(? AS nvarchar(200)) IS NULL
                        OR CHARINDEX(? COLLATE Latin1_General_100_CI_AI, m.MaBieuMau) > 0
                        OR CHARINDEX(? COLLATE Latin1_General_100_CI_AI, m.TenBieuMau) > 0)
                )
                SELECT totals.TotalElements, items.*
                FROM (SELECT COUNT_BIG(*) AS TotalElements FROM matching) AS totals
                OUTER APPLY (
                    SELECT * FROM matching ORDER BY MaBieuMau, SoPhienBan DESC, ID
                    OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                ) AS items
                ORDER BY items.MaBieuMau, items.SoPhienBan DESC, items.ID
                """, rows -> {
            var items = new ArrayList<Item>();
            long total = 0;
            while (rows.next()) {
                total = rows.getLong("TotalElements");
                if (rows.getObject("ID") != null) {
                    items.add(item(rows));
                }
            }
            return new Page(items, total);
        }, formCode, formCode, keyword, keyword, keyword, offset, size);
    }

    public Detail load(long id) {
        var header = jdbc.query("""
                SELECT m.ID, m.MaBieuMau, m.SoPhienBan, m.PhienBanGocID,
                       base.SoPhienBan AS PhienBanGocSo, m.TenBieuMau, m.DiemToiDa, m.HuongDanChung
                FROM dbo.RLBieuMau m
                LEFT JOIN dbo.RLBieuMau base ON base.ID = m.PhienBanGocID
                WHERE m.ID = ? AND m.DaNiemPhong = 1
                """, (row, index) -> new Header(item(row), row.getString("HuongDanChung")), id)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
        Item item = header.item();
        var groups = groups(id);
        var ratings = jdbc.query("""
                SELECT DiemToiThieu, TenXepLoai FROM dbo.RLXepLoai WHERE BieuMauID = ? ORDER BY DiemToiThieu
                """, (row, index) -> new Rating(score(row, "DiemToiThieu"), row.getString("TenXepLoai")), id);
        return new Detail(item.formVersionId(), item.formCode(), item.formVersion(), item.baseFormVersionId(),
                item.baseFormVersion(), item.title(), item.maxScore(), header.instructions(), groups, ratings);
    }

    private List<Group> groups(long id) {
        var criteria = new HashMap<String, List<Criterion>>();
        jdbc.query("""
                SELECT c.ID, c.NhomTieuChiID, c.MaNoiDung, c.LoaiDong, c.ThuTu, c.NoiDung, c.MucLuc,
                       c.DiemToiDa, c.TieuChiChaID
                FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID = c.NhomTieuChiID
                WHERE n.BieuMauID = ? ORDER BY n.ThuTu, c.ThuTu
                """, row -> {
            var criterion = new Criterion(row.getString("ID"), row.getString("MaNoiDung"),
                    row.getInt("LoaiDong") == 0 ? "SCORING" : "GUIDANCE", row.getInt("ThuTu"),
                    row.getString("NoiDung"), row.getString("MucLuc"), score(row, "DiemToiDa"),
                    row.getString("TieuChiChaID"));
            criteria.computeIfAbsent(row.getString("NhomTieuChiID"), key -> new ArrayList<>()).add(criterion);
        }, id);
        return jdbc.query("""
                SELECT ID, ThuTu, TenNhom, DiemToiDa FROM dbo.RLNhomTieuChi WHERE BieuMauID = ? ORDER BY ThuTu
                """, (row, index) -> new Group(row.getString("ID"), row.getInt("ThuTu"), row.getString("TenNhom"),
                score(row, "DiemToiDa"), criteria.getOrDefault(row.getString("ID"), List.of())), id);
    }

    private static Item item(ResultSet row) throws SQLException {
        return new Item(row.getString("ID"), row.getString("MaBieuMau"), row.getInt("SoPhienBan"),
                row.getString("PhienBanGocID"), row.getObject("PhienBanGocSo", Integer.class),
                row.getString("TenBieuMau"), score(row, "DiemToiDa"));
    }

    private static String score(ResultSet row, String column) throws SQLException {
        BigDecimal value = row.getBigDecimal(column);
        if (value == null) {
            return null;
        }
        // Preserve any significant hundredths in a previously sealed form.
        int scale = Math.max(1, value.stripTrailingZeros().scale());
        return value.setScale(scale).toPlainString();
    }

    private record Header(Item item, String instructions) {}

    public void lock(Command command) {
        String resource = "drl:form:" + command.actor() + ":" + command.kind() + ":" + command.key();
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.FORM, resource,
                "Could not acquire the form command lock");
    }

    public Optional<Saved> receipt(Command command) {
        return jdbc.query("""
                SELECT r.MaBamYeuCau, f.ID, f.MaBieuMau, f.SoPhienBan, f.PhienBanGocID
                FROM dbo.RLBieuMauBienNhan r JOIN dbo.RLBieuMau f ON f.ID=r.BieuMauID
                WHERE r.NguoiDungID=? AND r.LoaiLenh=? AND r.MaChongTrung=CONVERT(uniqueidentifier,?)
                """, (row, index) -> new Saved(row.getBytes(1),
                new Receipt(row.getString(2), row.getString(3), row.getInt(4), row.getString(5))),
                command.actor(), command.kind(), command.key().toString()).stream().findFirst();
    }

    /** Use the database's actual comparison rules and keep request indexes, independent of display order. */
    public void validateReferences(String payload) {
        jdbc.query("""
                WITH criteria AS (
                    SELECT CONVERT(int,g.[key]) AS groupIndex, CONVERT(int,c.[key]) AS rowIndex,
                           JSON_VALUE(c.value,'$.criterionCode') COLLATE DATABASE_DEFAULT AS code,
                           JSON_VALUE(c.value,'$.parentCriterionCode') COLLATE DATABASE_DEFAULT AS parentCode,
                           JSON_VALUE(c.value,'$.kind') AS kind
                    FROM OPENJSON(CAST(? AS nvarchar(max)),'$.groups') g
                    CROSS APPLY OPENJSON(g.value,'$.criteria') c
                ), numbered AS (
                    SELECT *, ROW_NUMBER() OVER (PARTITION BY groupIndex, code ORDER BY rowIndex) AS occurrence
                    FROM criteria
                )
                SELECT TOP (1) groupIndex, rowIndex, occurrence FROM numbered n
                WHERE occurrence > 1 OR (n.kind = 'GUIDANCE' AND NOT EXISTS (
                    SELECT 1 FROM criteria p WHERE p.groupIndex=n.groupIndex AND p.code=n.parentCode AND p.kind='SCORING'
                ))
                ORDER BY groupIndex, rowIndex
                """, (RowCallbackHandler) row -> {
            String path = "groups[" + row.getInt(1) + "].criteria[" + row.getInt(2) + "]";
            if (row.getLong(3) > 1) {
                throw DrlProblem.invalidField(path + ".criterionCode", "Mã dòng bị trùng trong nhóm.");
            }
            throw DrlProblem.invalidParent(path + ".parentCriterionCode");
        }, payload);
    }

    public Receipt create(Long baseId, String payload) {
        return jdbc.queryForObject("""
                EXEC dbo.RL_TaoBieuMau @BaseFormVersionID=?, @Payload=?
                """, (row, index) -> new Receipt(row.getString("FormVersionId"), row.getString("FormCode"),
                row.getInt("FormVersion"), row.getString("BaseFormVersionId")), baseId, payload);
    }

    public void audit(Command command, Receipt receipt) {
        String action = command.baseId() == null ? "RL_TAO_BIEU_MAU" : "RL_KE_THUA_BIEU_MAU";
        Map<String, String> details = command.baseId() == null ? Map.of()
                : Map.of("PhienBanGocID", receipt.baseFormVersionId());
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, command.actor(), null,
                command.key(), action, "RLBieuMau", receipt.formVersionId(), null, details));
    }

    public void record(Command command, byte[] fingerprint, Receipt receipt) {
        jdbc.update("""
                INSERT dbo.RLBieuMauBienNhan (NguoiDungID, LoaiLenh, MaChongTrung, MaBamYeuCau, BieuMauID)
                VALUES (?, ?, CONVERT(uniqueidentifier, ?), ?, ?)
                """, command.actor(), command.kind(), command.key().toString(), fingerprint,
                Long.parseLong(receipt.formVersionId()));
    }
}
