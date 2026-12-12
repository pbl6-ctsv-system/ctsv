package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.units.dto.UnitChangeDto;
import pbl6.ctsv.foundation.units.dto.UnitDataDto;
import pbl6.ctsv.foundation.units.mapper.UnitSourceMapper;
import pbl6.ctsv.foundation.units.repository.UnitSyncRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for SYNC-04.3 anti-redundant update rules on JdbcFoundationTarget and UnitSyncRepository. */
class JdbcFoundationTargetDiffTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void unchangedUpsertSkipsSqlUpdateEvenWhenMappingVersionChanges() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(77L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("Kinh");
            when(rs.getObject(4)).thenReturn(Boolean.TRUE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0");
        Long id = target.apply(conn, 10L, upsert("1001", JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(id).isEqualTo(77L);
        assertThat(executedSql).hasSize(1);
        assertThat(executedSql.getFirst()).startsWith("SELECT id,");
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));
    }

    @Test
    void returningAbsentRowZeroToOneTriggersUpdateWithSyncTimestamp() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(77L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("Kinh");
            when(rs.getObject(4)).thenReturn(Boolean.FALSE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget("ethnicities");
        Long id = target.apply(conn, 10L, upsert("1001", JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(id).isEqualTo(77L);
        assertThat(executedSql).anyMatch(sql ->
                sql.startsWith("UPDATE dbo.[dan_toc] SET ") && sql.contains("thoi_diem_dong_bo=SYSUTCDATETIME()"));
    }

    @Test
    void caseOnlyOrTrailingSpaceChangeTriggersUpdateDespiteCiCollation() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(88L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("kinh");
            when(rs.getObject(4)).thenReturn(Boolean.TRUE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget("ethnicities");
        target.apply(conn, 10L, upsert("1001", JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(executedSql).anyMatch(sql -> sql.startsWith("UPDATE dbo.[dan_toc] SET "));
    }

    @Test
    void resolvedForeignKeyOnlyChangeTriggersUpdateEvenWhenRawSourceIdMatches() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.[nganh_noi_bo]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(99L);
                when(rs.getObject(2)).thenReturn("NTQ-01");
                when(rs.getObject(3)).thenReturn("CNTT");
                when(rs.getObject(4)).thenReturn(10L); // old resolved FK ID
                when(rs.getObject(5)).thenReturn("80001"); // unchanged raw source ID
                when(rs.getObject(6)).thenReturn(null);
                when(rs.getObject(7)).thenReturn(null);
                when(rs.getObject(8)).thenReturn(null);
                when(rs.getObject(9)).thenReturn(null);
                when(rs.getObject(10)).thenReturn(Boolean.TRUE);
                when(rs.getObject(11)).thenReturn("normalized");
                when(rs.getObject(12)).thenReturn(null);
            } else if (sql.contains("FROM dbo.dong_bo_luot")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
            } else if (sql.contains("FROM dbo.dong_bo_trang_thai")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
                when(rs.getObject(2)).thenReturn(5L);
                when(rs.getBoolean(3)).thenReturn(false);
            } else if (sql.contains("FROM dbo.[nganh_quoc_gia]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(20L); // new resolved FK ID
            }
        });

        var target = new JdbcFoundationTarget("internal-majors");
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("internal-majors").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("code", "NTQ-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");
        Long id = target.apply(conn, 10L, upsert("2001", data));

        assertThat(id).isEqualTo(99L);
        assertThat(executedSql).anyMatch(sql ->
                sql.startsWith("UPDATE dbo.[nganh_noi_bo] SET ") && sql.contains("thoi_diem_dong_bo=SYSUTCDATETIME()"));
    }

    @Test
    void dirtyParentRejectsForeignKeyResolutionEvenWhenSourceEpochMatches() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.dong_bo_luot")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
            } else if (sql.contains("FROM dbo.dong_bo_trang_thai")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
                when(rs.getObject(2)).thenReturn(5L);
                when(rs.getBoolean(3)).thenReturn(true); // parent dirty!
            } else {
                when(rs.next()).thenReturn(false);
            }
        });

        var target = new JdbcFoundationTarget("internal-majors");
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("internal-majors").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("code", "NTQ-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");

        assertThatThrownBy(() -> target.apply(conn, 10L, upsert("2001", data)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FK_MAPPING_REQUIRED");
    }

    @Test
    void unknownDeleteSkipsZeroRowMarkAbsentUpdateAndReturnsNull() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> when(rs.next()).thenReturn(false));

        var deleteItem = JSON.createObjectNode()
                .put("source_id", "9999")
                .put("operation", "delete")
                .put("change_version", "5")
                .putNull("data");

        Long local = new JdbcFoundationTarget("ethnicities").apply(conn, 10L, deleteItem);

        assertThat(local).isNull();
        assertThat(executedSql).hasSize(1);
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));
    }

    @Test
    void valueEqualityDistinguishesNullZeroCaseDateIntegralAndEquivalentBigDecimalScale() {
        assertThat(JdbcFoundationTarget.valuesEqual(null, null)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(null, "")).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(null, BigDecimal.ZERO)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(BigDecimal.ZERO, new BigDecimal("0.0000000000"))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(new BigDecimal("1.5000000000"), new BigDecimal("1.5"))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(new BigDecimal("1.5000000000"), new BigDecimal("1.5000000001")))
                .isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual("abc", "ABC")).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual("abc", "abc ")).isFalse();

        // Date branch: equal, unequal, Date vs LocalDate, Date vs non-date.
        var d1 = Date.valueOf(LocalDate.of(2026, 9, 1));
        var d2 = Date.valueOf(LocalDate.of(2026, 9, 2));
        assertThat(JdbcFoundationTarget.valuesEqual(d1, Date.valueOf(LocalDate.of(2026, 9, 1)))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, d2)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, LocalDate.of(2026, 9, 1))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, LocalDate.of(2026, 9, 2))).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, "2026-09-01")).isFalse();

        // Integral and boolean branches.
        assertThat(JdbcFoundationTarget.valuesEqual((short) 2, 2)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual((short) 2, 3)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.TRUE, 1)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.FALSE, 0)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.FALSE, Boolean.TRUE)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.TRUE, 2)).isFalse();
    }

    @Test
    void markAbsentGuardsAgainstZeroToZeroAndUpdatesSyncTimestampOnOneToZero() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {});

        new JdbcFoundationTarget("ethnicities").markAbsent(conn, 10L, 1001L);

        assertThat(executedSql).singleElement().satisfies(sql -> {
            assertThat(sql).contains("dang_hien_dien_nguon=0");
            assertThat(sql).contains("thoi_diem_dong_bo=SYSUTCDATETIME()");
            assertThat(sql).contains("thoi_diem_cap_nhat=SYSUTCDATETIME()");
            assertThat(sql).contains("dang_hien_dien_nguon IS NULL OR dang_hien_dien_nguon<>0");
        });
    }

    @Test
    void unitSyncRepositoryDetectsEverySingleFieldChangeAndSkipsRedundantWrites() throws Exception {
        var existingTime = OffsetDateTime.parse("2026-11-11T00:00:00Z");
        var repo = new UnitSyncRepository(new UnitSourceMapper());

        // 1. Already absent (0 -> 0): delete must NOT execute UPDATE.
        var executedSql = new ArrayList<String>();
        Connection connAbsent = mockUnitConnection(executedSql, existingTime, false);
        repo.upsertPage(connAbsent, 10L, List.of(new UnitChangeDto("101", "delete", "5", null)));
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));

        // 1b. Active row (1 -> 0): delete MUST execute UPDATE with dang_hien_dien_nguon=0 and thoi_diem_dong_bo.
        executedSql.clear();
        Connection connActiveForDelete = mockUnitConnection(executedSql, existingTime, true);
        repo.upsertPage(connActiveForDelete, 10L, List.of(new UnitChangeDto("101", "delete", "5b", null)));
        assertThat(executedSql)
                .anySatisfy(sql -> {
                    assertThat(sql).startsWith("UPDATE dbo.don_vi SET ");
                    assertThat(sql).contains("dang_hien_dien_nguon=0");
                    assertThat(sql).contains("thoi_diem_dong_bo=");
                });

        // 1c. Unknown delete (existing == null): must NOT execute UPDATE.
        executedSql.clear();
        Connection connMissing = mockConnection(executedSql, (sql, rs) -> when(rs.next()).thenReturn(false));
        when(connMissing.getAutoCommit()).thenReturn(false);
        repo.upsertPage(connMissing, 10L, List.of(new UnitChangeDto("999", "delete", "5c", null)));
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));

        // 2. Unchanged active row (1 -> 1): upsert must NOT execute UPDATE.
        executedSql.clear();
        Connection connActive = mockUnitConnection(executedSql, existingTime, true);
        repo.upsertPage(connActive, 10L, List.of(new UnitChangeDto(
                "101", "upsert", "6",
                new UnitDataDto("DV01", "Khoa CNTT", "10", "2026-11-11T00:00:00Z", true, null, "K"))));
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));

        // 3. Isolated single-field changes while is_active stays true MUST execute UPDATE with thoi_diem_dong_bo.
        List<UnitDataDto> isolatedMutations = List.of(
                new UnitDataDto("DV02", "Khoa CNTT", "10", "2026-11-11T00:00:00Z", true, null, "K"),
                new UnitDataDto("DV01", "khoa cntt", "10", "2026-11-11T00:00:00Z", true, null, "K"),
                new UnitDataDto("DV01", "Khoa CNTT", "20", "2026-11-11T00:00:00Z", true, null, "K"),
                new UnitDataDto("DV01", "Khoa CNTT", "10", "2026-11-12T00:00:00Z", true, null, "K"),
                new UnitDataDto("DV01", "Khoa CNTT", "10", "2026-11-11T00:00:00Z", true, "L", "K"),
                new UnitDataDto("DV01", "Khoa CNTT", "10", "2026-11-11T00:00:00Z", true, null, "P"));
        for (UnitDataDto mutated : isolatedMutations) {
            executedSql.clear();
            Connection conn = mockUnitConnection(executedSql, existingTime, true);
            repo.upsertPage(conn, 10L, List.of(new UnitChangeDto("101", "upsert", "7", mutated)));
            assertThat(executedSql)
                    .as("Isolated mutation %s must trigger UPDATE", mutated)
                    .anyMatch(sql -> sql.startsWith("UPDATE dbo.don_vi SET ") && sql.contains("thoi_diem_dong_bo="));
        }

        // 4. reconcileMissing (1 -> 0) must update thoi_diem_dong_bo along with dang_hien_dien_nguon=0.
        executedSql.clear();
        repo.reconcileMissing(connActive, 10L);
        assertThat(executedSql).singleElement().satisfies(sql -> {
            assertThat(sql).contains("dang_hien_dien_nguon=0");
            assertThat(sql).contains("thoi_diem_dong_bo=");
            assertThat(sql).contains("d.dang_hien_dien_nguon<>0");
        });
    }

    private static Connection mockUnitConnection(
            List<String> executedSql, OffsetDateTime existingTime, boolean active) throws Exception {
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true);
            when(rs.getLong(1)).thenReturn(55L);
            when(rs.getString(2)).thenReturn("DV01");
            when(rs.getString(3)).thenReturn("Khoa CNTT");
            when(rs.getString(4)).thenReturn("10");
            when(rs.getObject(5, OffsetDateTime.class)).thenReturn(existingTime);
            when(rs.getObject(6)).thenReturn(active);
            when(rs.getString(7)).thenReturn(null);
            when(rs.getString(8)).thenReturn("K");
        });
        when(conn.getAutoCommit()).thenReturn(false);
        return conn;
    }

    private static ObjectNode upsert(String sourceId, ObjectNode data) {
        var item = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        item.putNull("change_version");
        item.set("data", data);
        return item;
    }

    private interface ResultSetStub {
        void configure(String sql, ResultSet rs) throws Exception;
    }

    private static Connection mockConnection(List<String> executedSql, ResultSetStub stub) throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.prepareStatement(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            executedSql.add(sql);
            PreparedStatement ps = mock(PreparedStatement.class);
            ResultSet rs = mock(ResultSet.class);
            stub.configure(sql, rs);
            when(ps.executeQuery()).thenReturn(rs);
            when(ps.executeUpdate()).thenReturn(1);
            return ps;
        });
        return conn;
    }
}
