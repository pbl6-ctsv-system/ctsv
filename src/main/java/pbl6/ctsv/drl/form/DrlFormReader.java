package pbl6.ctsv.drl.form;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.support.DrlProblem;

/** Internal sealed form projections. The calling service authorizes every read, including cache hits. */
public final class DrlFormReader {
    public record Page(List<Item> items, int number, int size, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record Item(String formVersionId, String formCode, int formVersion, String baseFormVersionId,
                       Integer baseFormVersion, String title, String maxScore) {}

    public record Detail(String formVersionId, String formCode, int formVersion, String baseFormVersionId,
                         Integer baseFormVersion, String title, String maxScore, String generalInstructions,
                         List<Group> groups, List<Rating> ratingThresholds) {
        public Detail {
            groups = List.copyOf(groups);
            ratingThresholds = List.copyOf(ratingThresholds);
        }
    }

    public record Group(String groupId, int displayOrder, String name, String maxScore, List<Criterion> criteria) {
        public Group {
            criteria = List.copyOf(criteria);
        }
    }

    public record Criterion(String criterionId, String criterionCode, String kind, int displayOrder, String content,
                            String outlineLabel, String maxScore, String parentCriterionId) {}

    public record Rating(String minScore, String label) {}

    private final JdbcTemplate jdbc;
    private final DrlFormCache cache = new DrlFormCache(this::load);

    public DrlFormReader(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    public Page list(int page, int size, String formCode) {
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
            return new Page(items, page, size, total);
        }, formCode, formCode, offset, size);
    }

    public Detail read(long id) {
        return cache.read(id);
    }

    private Detail load(long id) {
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
}
