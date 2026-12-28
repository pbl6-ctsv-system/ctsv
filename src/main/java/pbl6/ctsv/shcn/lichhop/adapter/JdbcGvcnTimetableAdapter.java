package pbl6.ctsv.shcn.lichhop.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.GvcnTimetablePort;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

public final class JdbcGvcnTimetableAdapter implements GvcnTimetablePort {
    private static final Logger LOG = LoggerFactory.getLogger(JdbcGvcnTimetableAdapter.class);
    // Keep readiness and teaching conflicts on the same source, semester and staff mapping.
    private static final String SEMESTER_COURSES = """
        WITH courses AS (
            SELECT lhp.he_thong_nguon_id, lhp.ma_lop_hoc_phan, cb.ma_cb AS teacher_code
            FROM dbo.lop_hoc_phan lhp
            JOIN dbo.hoc_ky hk ON hk.id=lhp.hoc_ky_id
              AND hk.he_thong_nguon_id=lhp.he_thong_nguon_id AND hk.dang_hien_dien_nguon=1
            JOIN dbo.can_bo cb ON cb.id=lhp.can_bo_id
              AND cb.he_thong_nguon_id=lhp.he_thong_nguon_id AND cb.dang_hien_dien_nguon=1
            WHERE lhp.he_thong_nguon_id=? AND hk.ma=? AND lhp.dang_hien_dien_nguon=1
              AND NULLIF(TRIM(cb.ma_cb),'') IS NOT NULL
        )
        """;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final LichHopSchedulingProperties properties;
    private final String sourceCode;

    public JdbcGvcnTimetableAdapter(JdbcTemplate jdbc, ObjectMapper json,
            LichHopSchedulingProperties properties, String sourceCode) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
        this.sourceCode = sourceCode;
    }

    @Override
    public List<GvcnBusySlot> loadBusySlots(String semester, Set<String> teachers, LocalDate from,
            LocalDate until) {
        JdbcSchedulingSupport.dates(from, until);
        JdbcSchedulingSupport.code(semester, 32);
        Objects.requireNonNull(teachers);
        teachers.forEach(code -> JdbcSchedulingSupport.code(code, 32));
        long source = JdbcSchedulingSupport.source(jdbc, sourceCode);
        boolean present = Boolean.TRUE.equals(jdbc.queryForObject(
                SEMESTER_COURSES + "SELECT CASE WHEN EXISTS(SELECT 1 FROM courses) THEN 1 ELSE 0 END",
                Boolean.class, source, semester));
        if (!present) {
            if (properties.isRequireLopHocPhanData())
                throw new SchedulingDataFailure("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN",
                        "Chưa nạp dữ liệu lớp học phần của học kỳ; cần nạp trước khi xếp lịch.");
            LOG.warn(
                    "SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN: teaching coverage is incomplete; strict mode is disabled");
        }
        if (teachers.isEmpty())
            return List.of();
        final String payload;
        try {
            payload = json.writeValueAsString(new TreeSet<>(teachers));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot encode teacher set", e);
        }
        var result = new ArrayList<>(jdbc.query(
                SEMESTER_COURSES
                        + """
            SELECT c.teacher_code, ls.ngay_su_dung_nguon slot_date,
                   CONVERT(int,ls.tiet_dau_nguon) first_period, CONVERT(int,ls.tiet_cuoi_nguon) last_period
            FROM courses c
            JOIN dbo.lich_su_dung_phong ls ON ls.he_thong_nguon_id=c.he_thong_nguon_id
              AND c.ma_lop_hoc_phan COLLATE Latin1_General_100_BIN2 = ls.ma_lop_hoc_phan_nguon COLLATE Latin1_General_100_BIN2
            WHERE ls.dang_hien_dien_nguon=1
              AND ls.ngay_su_dung_nguon BETWEEN ? AND ?
              AND ISNULL(ls.co_ngay_le_nguon,0)<>1
              AND c.teacher_code COLLATE Latin1_General_100_BIN2 IN
                (SELECT CONVERT(varchar(32),[value]) COLLATE Latin1_General_100_BIN2 FROM OPENJSON(?))
            """,
                (row, index) -> {
                    var periods = JdbcSchedulingSupport.periods(row, properties.getMaxPeriodsPerDay());
                    return periods == null ? null
                            : new GvcnBusySlot(row.getString("teacher_code"),
                                    row.getObject("slot_date", LocalDate.class), periods, null);
                }, source, semester, from, until, payload));
        // Deliberately NOT semester-filtered: existing SHCN meetings in any round can conflict.
        result.addAll(jdbc.query("""
            SELECT l.ma_giao_vien teacher_code,l.ngay_hop slot_date,
                   CONVERT(int,l.tiet_dau) first_period,CONVERT(int,l.tiet_cuoi) last_period,l.id meeting_id
            FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_dot_sinh_hoat d ON d.id=l.ma_dot
            WHERE l.trang_thai_xep_lich='DA_XEP_LICH'
              AND l.ngay_hop BETWEEN ? AND ? AND l.ma_giao_vien COLLATE Latin1_General_100_BIN2 IN
                (SELECT CONVERT(varchar(32),[value]) COLLATE Latin1_General_100_BIN2 FROM OPENJSON(?))
            """, (row, index) -> {
            var periods = JdbcSchedulingSupport.periods(row, properties.getMaxPeriodsPerDay());
            return periods == null ? null
                    : new GvcnBusySlot(row.getString("teacher_code"),
                            row.getObject("slot_date", LocalDate.class), periods, row.getLong("meeting_id"));
        }, from, until, payload));
        return result.stream().filter(Objects::nonNull).distinct()
                .sorted(Comparator.comparing(GvcnBusySlot::teacherCode).thenComparing(GvcnBusySlot::date)
                        .thenComparingInt(slot -> slot.periods().firstPeriod()))
                .toList();
    }

    @Override
    public Set<LocalDate> loadHolidayDates(LocalDate from, LocalDate until) {
        JdbcSchedulingSupport.dates(from, until);
        long source = JdbcSchedulingSupport.source(jdbc, sourceCode);
        return Set.copyOf(jdbc.query("""
            SELECT DISTINCT ngay_su_dung_nguon FROM dbo.lich_su_dung_phong
            WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1
              AND ngay_su_dung_nguon BETWEEN ? AND ? AND co_ngay_le_nguon=1
            """, (row, index) -> row.getObject(1, LocalDate.class), source, from, until));
    }
}
