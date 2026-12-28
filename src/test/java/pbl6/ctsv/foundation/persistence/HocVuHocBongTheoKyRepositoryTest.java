package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.repository.HocVuHocBongTheoKyRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real provider/row mapping; JDBC transport mocked. SQL execution is covered separately. */
class HocVuHocBongTheoKyRepositoryTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final HocVuHocBongTheoKySource source = new HocVuHocBongTheoKyRepository(jdbc, new ObjectMapper());
    final List<String> queries = new ArrayList<>();
    final List<Map<String, Object>> students = List.of(
        row("candidate_id", 7L, "id", 7L, "mssv", "SYN-7", "ho_ten", "SYN A", "dang_hien_dien_nguon", true),
        row("candidate_id", 8L, "id", 8L, "mssv", "SYN-8", "ho_ten", "SYN B", "dang_hien_dien_nguon", true));
    final List<Map<String, Object>> academic = List.of(
        row("id", 30L, "sinh_vien_id", 7L, "chuong_trinh_dao_tao_id", 10L,
            "diem_tb_hoc_bong", new BigDecimal("8.5"), "diem_ren_luyen_nguon", "80"),
        row("id", 31L, "sinh_vien_id", 8L, "chuong_trinh_dao_tao_id", 10L,
            "diem_tb_hoc_bong", null, "diem_ren_luyen_nguon", null));
    final List<Map<String, Object>> fees = List.of(
        row("id", 40L, "sinh_vien_id", 7L, "hoc_phi_da_nop", new BigDecimal("10000000.1234567890")),
        row("id", 41L, "sinh_vien_id", 8L, "hoc_phi_da_nop", new BigDecimal("20000000")));
    long orphanCount;
    boolean assessmentPage;

    @BeforeEach @SuppressWarnings("unchecked") void configureJdbc() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenAnswer(call -> {
            recordQuery(call.getArgument(0), (Object[]) call.getRawArguments()[2]);
            return orphanCount;
        });
        when(jdbc.queryForList(anyString(), eq(Long.class), any(Object[].class))).thenAnswer(call -> {
            String sql = call.getArgument(0); Object[] args = (Object[]) call.getRawArguments()[2];
            recordQuery(sql, args);
            return selected(args).stream().map(r -> (Long) r.get("id")).toList();
        });
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(call -> {
            String sql = call.getArgument(0); Object[] args = (Object[]) call.getRawArguments()[2];
            recordQuery(sql, args);
            List<Map<String, Object>> rows;
            if (sql.contains("FROM selected x LEFT JOIN dbo.sinh_vien s")) {
                assertThat(sql).contains("x.sinh_vien_id AS candidate_id", "ON x.sinh_vien_id=s.id");
                rows = students;
            }
            else if (sql.contains("FROM dbo.du_lieu_hoc_vu_dong_bo h")) rows = academic;
            else if (sql.contains("FROM dbo.hoc_phi_sinh_vien_ky f")) rows = fees;
            else if (sql.contains("FROM dbo.diem_ky_hoc d")) rows = List.of();
            else if (sql.contains("FROM dbo.chuong_trinh_dao_tao"))
                return map(List.of(row("id", 10L, "nganh_quoc_gia_id", 20L, "loai_ctdt_nguon", "CN")), call.getArgument(1));
            else throw new AssertionError("Unexpected provider query");
            Set<Long> ids = new HashSet<>(selected(args).stream().map(r -> (Long) r.get("id")).toList());
            return map(rows.stream().filter(r -> ids.contains((Long) r.getOrDefault("sinh_vien_id", r.get("id")))).toList(), call.getArgument(1));
        });
    }

    @AfterEach void clearTransaction() { TransactionSynchronizationManager.clear(); }

    @Test void readsAcademicMembershipWithoutProgressAndRetainsNullAverageTuition() {
        var data = source.doc(21, List.of(10L));
        assertThat(data.sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id).containsExactly(7L, 8L);
        assertThat(data.thanhVien()).extracting(
            HocVuHocBongTheoKySource.ThanhVien::id,
            HocVuHocBongTheoKySource.ThanhVien::sinhVienId,
            HocVuHocBongTheoKySource.ThanhVien::chuongTrinhId)
            .containsExactly(tuple(30L, 7L, 10L), tuple(31L, 8L, 10L));
        assertThat(data.hocVu()).allSatisfy(h -> assertThat(h.hocVu().chuongTrinhId()).isEqualTo(10L));
        assertThat(data.hocVu().getLast().hocVu().diemTrungBinhHocBong()).isNull();
        assertThat(data.hocPhi()).extracting(HocVuHocBongTheoKySource.HocPhi::sinhVienId).containsExactly(7L, 8L);
        assertThat(data.hocPhi().stream().map(HocVuHocBongTheoKySource.HocPhi::hocPhiDaNop).reduce(BigDecimal.ZERO, BigDecimal::add))
            .isEqualByComparingTo("30000000.1234567890");
        assertThat(queries).anySatisfy(sql -> assertThat(sql).contains("SELECT DISTINCT sinh_vien_id", "hoc_ky_id=?", "dang_hien_dien_nguon=1"));
    }

    @Test void keysetPageKeepsTheNullAverageStudentAndExactTuition() {
        var page = source.docTrang(21, List.of(10L), 7, 200);
        assertThat(page.sinhVienIds()).containsExactly(8L);
        assertThat(page.nextAfterStudentId()).isNull();
        assertThat(page.duLieu().sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id).containsExactly(8L);
        assertThat(page.duLieu().hocVu().getFirst().hocVu().diemTrungBinhHocBong()).isNull();
        assertThat(page.duLieu().hocPhi().getFirst().hocPhiDaNop()).isEqualByComparingTo("20000000");
        assertThat(queries).anyMatch(sql -> sql.contains("SELECT TOP(?) sinh_vien_id"));
    }

    @Test void revisionIsStableUntilAnIncludedFeeChanges() {
        String before = source.doc(21, List.of(10L)).phienDuLieu();
        assertThat(source.doc(21, List.of(10L)).phienDuLieu()).isEqualTo(before);
        fees.getLast().put("hoc_phi_da_nop", new BigDecimal("20000001"));
        assertThat(source.doc(21, List.of(10L)).phienDuLieu()).isNotEqualTo(before);
    }

    @Test void assessmentPageRoutesMissingPeriodProgrammeUsingCurrentProgramme() {
        assessmentPage = true;
        academic.getLast().put("chuong_trinh_dao_tao_id", null);
        students.getLast().put("chuong_trinh_hien_tai_id", 10L);
        var data = source.docTrangCanhBao(21, List.of(10L), 7, 200).duLieu();
        assertThat(data.thanhVien()).singleElement().satisfies(member -> {
            assertThat(member.sinhVienId()).isEqualTo(8L);
            assertThat(member.chuongTrinhId()).isEqualTo(10L);
        });
        assertThat(data.hocVu()).singleElement().satisfies(h -> assertThat(h.hocVu().chuongTrinhId()).isNull());
        assertThat(queries).anySatisfy(sql -> assertThat(sql).contains(
            "UNION SELECT id AS sinh_vien_id FROM dbo.sinh_vien", "s.chuong_trinh_hien_tai_id"));
    }

    @Test void orphanAcademicIdentityIsStillRejected() {
        orphanCount = 1;
        assertThatThrownBy(() -> source.doc(21, List.of(10L))).hasMessage("SCOPE_SOURCE_UNAVAILABLE");
    }

    @Test void pagingLimitRemainsAtMost200() {
        assertThatThrownBy(() -> source.docTrang(21, List.of(10L), 0, 201)).isInstanceOf(IllegalArgumentException.class);
        assertThat(queries).isEmpty();
    }

    private void recordQuery(String sql, Object[] args) {
        queries.add(sql);
        assertThat(sql).doesNotContain("tien_do_sinh_vien");
        if (!assessmentPage) assertThat(sql).doesNotContain("chuong_trinh_hien_tai_id");
        assertThat(sql.chars().filter(c -> c == '?').count()).isEqualTo(args.length);
    }

    private List<Map<String, Object>> selected(Object[] args) {
        if (args.length < 4) return students;
        int limit = ((Number) args[2]).intValue(); long after = ((Number) args[3]).longValue();
        return students.stream().filter(r -> (Long) r.get("id") > after).limit(limit).toList();
    }

    private static Map<String, Object> row(Object... values) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) row.put((String) values[i], values[i + 1]);
        return row;
    }

    private static List<Object> map(List<Map<String, Object>> rows, RowMapper<?> mapper) throws Exception {
        List<Object> result = new ArrayList<>(); int index = 0;
        for (var row : rows) {
            ResultSet rs = mock(ResultSet.class);
            when(rs.getLong(anyString())).thenAnswer(c -> row.get(c.getArgument(0)) instanceof Number n ? n.longValue() : 0L);
            when(rs.getString(anyString())).thenAnswer(c -> Objects.toString(row.get(c.getArgument(0)), null));
            when(rs.getBoolean(anyString())).thenAnswer(c -> Boolean.TRUE.equals(row.get(c.getArgument(0))));
            when(rs.getBigDecimal(anyString())).thenAnswer(c -> row.get(c.getArgument(0)));
            when(rs.getObject(anyString())).thenAnswer(c -> row.get(c.getArgument(0)));
            result.add(mapper.mapRow(rs, index++));
        }
        return result;
    }
}
