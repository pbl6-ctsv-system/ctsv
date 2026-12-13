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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for SYNC-04.3 anti-redundant update rules on JdbcFoundationTarget. */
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
            if (sql.contains("FROM dbo.[chuong_trinh_dao_tao]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(99L);
                when(rs.getObject(2)).thenReturn("CT-01");
                when(rs.getObject(3)).thenReturn("CNTT");
                when(rs.getObject(4)).thenReturn(10L); // old resolved FK ID
                when(rs.getObject(5)).thenReturn("80001"); // unchanged raw source ID
                // Remaining program attributes and plan FKs are null.
                when(rs.getObject(23)).thenReturn(Boolean.TRUE);
                when(rs.getObject(24)).thenReturn("normalized");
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

        var target = new JdbcFoundationTarget("programs");
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("programs").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");
        Long id = target.apply(conn, 10L, upsert("2001", data));

        assertThat(id).isEqualTo(99L);
        assertThat(executedSql).anyMatch(sql ->
                sql.startsWith("UPDATE dbo.[chuong_trinh_dao_tao] SET ") && sql.contains("thoi_diem_dong_bo=SYSUTCDATETIME()"));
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

        var target = new JdbcFoundationTarget("programs");
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("programs").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");

        assertThatThrownBy(() -> target.apply(conn, 10L, upsert("2001", data)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FK_MAPPING_REQUIRED");
    }

    @Test
    void applyChangeWithVerifiedParentsSkipsPerRowEpochQueriesWhileStillResolvingForeignKey() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.[nganh_quoc_gia]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(501L);
            } else if (sql.startsWith("INSERT dbo.[chuong_trinh_dao_tao]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(901L);
            } else {
                when(rs.next()).thenReturn(false);
            }
        });

        var target = new JdbcFoundationTarget("programs");
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("programs").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");

        var applied = target.applyChangeWithVerifiedParents(conn, 10L, upsert("2001", data));
        assertThat(applied).isEqualTo(new SyncTarget.Applied(901L, true));
        assertThat(executedSql)
                .noneMatch(sql -> sql.contains("dong_bo_luot") || sql.contains("dong_bo_trang_thai"));
        assertThat(executedSql).filteredOn(sql -> sql.contains("FROM dbo.[nganh_quoc_gia]"))
                .singleElement().asString()
                .contains("he_thong_nguon_id=?", "ma_dinh_danh_ben_ngoai=?")
                .doesNotContain("dang_hien_dien_nguon");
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
        assertThat(executedSql.getFirst()).contains("UPDLOCK", "HOLDLOCK");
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
            assertThat(sql).contains("AND dang_hien_dien_nguon=1")
                    .doesNotContain("dang_hien_dien_nguon IS NULL");
        });
    }

    @Test
    void unitTargetDetectsEveryFieldChangeAndSkipsRedundantWrites() throws Exception {
        var target = new JdbcFoundationTarget("units");
        var sql = new ArrayList<String>();
        var original = SyncTargetSchemaAndMappingIT.unit("DV01", "Khoa CNTT", "10", true);
        var conn = mockConnection(sql, (query, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(101L);
            when(rs.getObject(2)).thenReturn("DV01");
            when(rs.getObject(3)).thenReturn("Khoa CNTT");
            when(rs.getObject(4)).thenReturn("10");
            when(rs.getObject(5, OffsetDateTime.class))
                    .thenReturn(OffsetDateTime.parse("2026-11-12T07:00:00.1234567+07:00"));
            when(rs.getObject(6)).thenReturn(true);
            when(rs.getObject(8)).thenReturn("K");
            when(rs.getObject(9)).thenReturn("normalized");
        });
        assertThat(target.applyChange(conn, 10L, upsert("101", original))).isEqualTo(new SyncTarget.Applied(101L, true));
        assertThat(sql).noneMatch(q -> q.startsWith("UPDATE "));
        for (var mutated : List.of(
                original.deepCopy().put("unit_code", "DV02"),
                original.deepCopy().put("unit_name", "khoa cntt"),
                original.deepCopy().put("department_code", "20"),
                original.deepCopy().put("updated_at", "2026-11-11T00:00:00Z"),
                original.deepCopy().put("archive_status", "L"),
                original.deepCopy().put("unit_classification", "P"),
                original.deepCopy().put("is_active", false))) {
            sql.clear();
            var result = target.applyChange(conn, 10L, upsert("101", mutated));
            assertThat(result.present()).isEqualTo(mutated.path("is_active").booleanValue());
            assertThat(sql).as("Isolated mutation %s", mutated)
                    .anyMatch(q -> q.startsWith("UPDATE dbo.[don_vi] SET ") && q.contains("thoi_diem_dong_bo="));
        }
        sql.clear();
        target.markAbsent(conn, 10L, 101);
        assertThat(sql).singleElement().satisfies(query -> assertThat(query)
                .contains("dang_hien_dien_nguon=0", "thoi_diem_dong_bo=", "AND dang_hien_dien_nguon=1"));
        sql.clear();
        var missing = mockConnection(sql, (query, rs) -> when(rs.next()).thenReturn(false));
        assertThat(target.apply(missing, 10L, SyncTargetTestSupport.deleteItem(999, 7))).isNull();
        assertThat(sql).noneMatch(q -> q.startsWith("UPDATE ") || q.startsWith("INSERT "));
    }

    @Test
    void verifyDagParentsReturnsFalseForUnregisteredResourceAndTrueForRootResource() throws Exception {
        var sql = new ArrayList<String>();
        Connection conn = mockConnection(sql, (q, rs) -> {});
        var epoch = java.util.UUID.randomUUID();
        assertThat(SyncStoreGuards.verifyDagParentsInTransaction(conn, 10L, "synthetic-unregistered", epoch)).isFalse();
        assertThat(SyncStoreGuards.verifyDagParentsInTransaction(conn, 10L, "units", epoch)).isTrue();
        assertThat(sql).isEmpty();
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
