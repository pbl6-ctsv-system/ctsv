package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.shcn.lichhop.adapter.*;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.*;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;
import static org.assertj.core.api.Assertions.*;

/**
 * CV05-T03..T10, SQL SERVER ONLY. Never auto-provisions/migrates a DB. Every fixture rolls back.
 * Run only after owner explicitly authorizes a NEW CV-05 test database and applies migrations.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LichHopAdaptersIT {
    private final LocalDate day = LocalDate.of(2026, 12, 12);
    private JdbcTemplate jdbc;
    private DataSourceTransactionManager manager;
    private TransactionStatus transaction;
    private GvcnTimetablePort teachers;
    private RoomAllocationPort rooms;
    private long source, otherSource;
    private String run, sourceCode, semester, teacher;

    @BeforeAll void authorizedDatabase() throws Exception {
        DataSource ds = testDatabase();
        jdbc = new JdbcTemplate(ds);
        jdbc.setQueryTimeout(15);
        manager = new DataSourceTransactionManager(ds);
    }
    @BeforeEach void rollbackFixture() {
        transaction = manager.getTransaction(new DefaultTransactionDefinition());
        run = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        sourceCode = "CV05-" + run;
        semester = "T" + run;
        teacher = "GV" + run;
        source = id("INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong) VALUES(?,N'CV05 synthetic',N'SIS',1)", sourceCode);
        otherSource = id("INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong) VALUES(?,N'CV05 other source',N'SIS',1)", "OTHER-" + run);
        var properties = new LichHopSchedulingProperties();
        teachers = new JdbcGvcnTimetableAdapter(jdbc, new ObjectMapper(), properties, sourceCode);
        rooms = new JdbcLocalRoomAllocationAdapter(jdbc, properties, sourceCode);
    }
    @AfterEach void rollback() { if (transaction != null && !transaction.isCompleted()) manager.rollback(transaction); }

    @Test void r8TeacherFlagsHolidaysBinaryCourseJoinAndSourcePresence() {
        String course = course(teacher);
        usage(source, course, "F101", 1, 2, 0, 0, 0, 0, true);
        usage(source, course, "F101", 3, 4, 1, 0, 0, 0, true);
        usage(source, course, "F101", 5, 6, 0, 1, 0, 0, true);
        usage(source, course, "F101", 7, 8, 0, 0, 0, 1, true);
        usage(source, course, "F101", 9, 10, 0, 0, 1, 0, true);
        usage(source, course, "F101", 11, 12, 0, 0, 0, 0, false);
        usage(otherSource, course, "F101", 11, 12, 0, 0, 0, 0, true);
        usage(source, course.toLowerCase(Locale.ROOT), "F101", 13, 14, 0, 0, 0, 0, true);
        assertThat(teachers.loadBusySlots(semester, Set.of(teacher), day, day)).extracting(GvcnBusySlot::periods)
            .containsExactly(new PeriodSlot(1, 2), new PeriodSlot(3, 4), new PeriodSlot(5, 6), new PeriodSlot(7, 8));
        // Holiday extraction is independent of course/teacher mappings.
        assertThat(teachers.loadHolidayDates(day, day)).containsExactly(day);
    }

    @Test void anotherSemesterAndRemovedOrUnmappedRecordsCannotMakeTeachersLookFree() {
        String code = course(teacher);
        usage(source, code, "F101", 1, 2, 0, 0, 0, 0, true);
        assertThat(teachers.loadBusySlots(semester, Set.of(teacher), day, day)).hasSize(1);
        assertMissingSemester(semester + "X");
        jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE he_thong_nguon_id=?", source);
        assertMissingSemester(semester);
        jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=1 WHERE he_thong_nguon_id=?", source);
        jdbc.update("UPDATE dbo.can_bo SET dang_hien_dien_nguon=0 WHERE he_thong_nguon_id=?", source);
        assertMissingSemester(semester);
        jdbc.update("UPDATE dbo.can_bo SET dang_hien_dien_nguon=1 WHERE he_thong_nguon_id=?", source);
        jdbc.update("UPDATE dbo.lop_hoc_phan SET dang_hien_dien_nguon=0 WHERE he_thong_nguon_id=?", source);
        assertMissingSemester(semester);
        jdbc.update("UPDATE dbo.lop_hoc_phan SET dang_hien_dien_nguon=1,can_bo_id=NULL WHERE he_thong_nguon_id=?", source);
        assertMissingSemester(semester);
    }

    private void assertMissingSemester(String code) {
        assertThatThrownBy(() -> teachers.loadBusySlots(code, Set.of(teacher), day, day))
            .isInstanceOf(SchedulingDataFailure.class).extracting("code").isEqualTo("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN");
    }

    @Test void r8PhysicalRoomOccupancyIgnoresHiddenOnlineAndHolidayButIncludesExam() {
        usage(source, null, "F101", 1, 2, 0, 0, 0, 0, true);
        usage(source, null, "F101", 3, 4, 0, 0, 0, 1, true);
        usage(source, null, "F101", 5, 6, 1, 0, 0, 0, true);
        usage(source, null, "F101", 7, 8, 0, 1, 0, 0, true);
        usage(source, null, "F101", 9, 10, 0, 0, 1, 0, true);
        usage(otherSource, null, "F101", 11, 12, 0, 0, 0, 0, true);
        usage(source, null, "F101", 11, 12, 0, 0, 0, 0, false);
        usage(source, null, "F101", null, 12, 0, 0, 0, 0, true);
        usage(source, null, "F101", 12, 11, 0, 0, 0, 0, true);
        assertThat(rooms.loadRoomBusyAndLockSlots(day, day)).extracting(RoomBusyInterval::periods)
            .containsExactlyInAnyOrder(new PeriodSlot(1, 2), new PeriodSlot(3, 4));
    }

    @Test void catalogOrderFiltersFallbackAndUnavailableRooms() {
        for (String building : List.of("S", "G", "C", "A", "B", "E", "H", "F", "AVL", "HL", "P")) {
            room(source, building + run, building, 0, 0, true);
        }
        room(source, "UNUSED" + run, "F", 1, 0, true);
        room(source, "LOCKED" + run, "F", 0, 1, true);
        room(source, "ABSENT" + run, "F", 0, 0, false);
        room(otherSource, "OTHER" + run, "F", 0, 0, true);
        assertThat(rooms.loadActiveRooms()).extracting(RoomInfo::building).containsExactly("F", "H", "E", "B", "A", "C", "G", "S");
        // Remove priority rooms only in this rollback fixture; fallback remains ordered.
        jdbc.update("UPDATE dbo.phong_hoc SET co_khoa_nguon=1 WHERE he_thong_nguon_id=? AND ma_giang_duong_nguon IN('F','H','E')", source);
        assertThat(rooms.loadActiveRooms()).extracting(RoomInfo::building).containsExactly("B", "A", "C", "G", "S");
    }

    @Test void locksIntersectBothDateRangesAndApplySessionsWeekendAndConservativeDefault() {
        lock("MORNING", "F1", day.minusDays(2), day.plusDays(1), day, day.plusDays(2), 0, 0, 1, 0, 0);
        lock("AFTERNOON", "H1", day, day, day, day, 0, 0, 0, 1, 0);
        lock("EVENING", "E1", day, day, day, day, 0, 0, 0, 0, 1);
        lock("WEEKEND", "B1", day, day.plusDays(1), day, day.plusDays(1), 1, 1, 1, 0, 0);
        lock("EMPTY", "A1", day, day, day, day, 0, 0, 0, 0, 0);
        lock("DISJOINT", "S1", day.minusDays(2), day.minusDays(1), day, day.plusDays(1), 0, 0, 1, 1, 1);
        var busy = rooms.loadRoomBusyAndLockSlots(day, day.plusDays(2));
        assertThat(busy).containsExactlyInAnyOrder(
            new RoomBusyInterval("F1", day, new PeriodSlot(1, 5), null),
            new RoomBusyInterval("F1", day.plusDays(1), new PeriodSlot(1, 5), null),
            new RoomBusyInterval("H1", day, new PeriodSlot(6, 10), null),
            new RoomBusyInterval("E1", day, new PeriodSlot(11, 14), null),
            new RoomBusyInterval("B1", day, new PeriodSlot(1, 14), null),
            new RoomBusyInterval("B1", day.plusDays(1), new PeriodSlot(1, 14), null),
            new RoomBusyInterval("A1", day, new PeriodSlot(1, 14), null));
    }

    @Test void shcnOccupancyIncludesDraftAndPublishedRoundsAndOnlineTeachers() {
        course(teacher);
        room(source, "F1", "F", 0, 0, true);
        room(source, "H1", "H", 0, 0, true);
        long own = meeting("OFFLINE", "F1", false, 11, 12);
        long online = meeting("ONLINE", null, false, 1, 2);
        long published = meeting("OFFLINE", "H1", true, 11, 12);
        assertThat(teachers.loadBusySlots(semester, Set.of(teacher), day, day)).extracting(GvcnBusySlot::meetingId)
            .containsExactlyInAnyOrder(own, online, published);
        var busy = rooms.loadRoomBusyAndLockSlots(day, day);
        assertThat(busy).extracting(RoomBusyInterval::meetingId).containsExactlyInAnyOrder(own, published);
        assertThat(rooms.findAvailableRooms(day, new PeriodSlot(12, 13), null)).extracting(RoomInfo::code).isEmpty();
        assertThat(rooms.findAvailableRooms(day, new PeriodSlot(12, 13), own)).extracting(RoomInfo::code).containsExactly("F1");
    }

    @Test void openJsonSupportsMoreThanSqlServersParameterLimitAndStrictMissingDataFails() {
        assertThatThrownBy(() -> teachers.loadBusySlots(semester, Set.of(teacher), day, day))
            .isInstanceOf(SchedulingDataFailure.class).extracting("code").isEqualTo("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN");
        String course = course(teacher);
        usage(source, course, "F1", 11, 12, 0, 0, 0, 0, true);
        var codes = new HashSet<String>();
        IntStream.range(0, 2200).forEach(i -> codes.add("GV" + i));
        codes.add(teacher);
        assertThat(teachers.loadBusySlots(semester, codes, day, day)).containsExactly(
            new GvcnBusySlot(teacher, day, new PeriodSlot(11, 12), null));
    }

    private long id(String sql, Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql + ";SELECT CAST(SCOPE_IDENTITY() AS bigint)", Long.class, args)); }
    private String course(String staff) {
        String code = "COURSE-" + UUID.randomUUID();
        long term = id("INSERT dbo.hoc_ky(ma,ten,he_thong_nguon_id,dang_hien_dien_nguon) VALUES(?,N'CV05 semester',?,1)", semester, source);
        long lecturer = id("INSERT dbo.can_bo(ma_cb,ho_ten,he_thong_nguon_id,dang_hien_dien_nguon) VALUES(?,N'CV05 teacher',?,1)", staff, source);
        jdbc.update("""
            INSERT dbo.lop_hoc_phan(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_lop_hoc_phan,
                                    hoc_ky_id,can_bo_id,ngay_cap_nhat_nguon,dang_hien_dien_nguon)
            VALUES(?,?,?,?,?,SYSUTCDATETIME(),1)
            """, source, UUID.randomUUID().toString(), code, term, lecturer);
        return code;
    }
    private void usage(long src, String course, String room, Integer first, Integer last, int hidden, int online, int holiday, int exam, boolean present) {
        jdbc.update("""
            INSERT dbo.lich_su_dung_phong(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,
              ma_lop_hoc_phan_nguon,ma_phong_tham_chieu,ngay_su_dung_nguon,tiet_dau_nguon,tiet_cuoi_nguon,
              co_an_nguon,co_hoc_truc_tuyen_nguon,co_ngay_le_nguon,co_lich_thi_nguon,ma_nghi_bu_tham_chieu)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, src, UUID.randomUUID().toString(), present, course, room, day, first, last, hidden, online, holiday, exam, "KEEP-MAKEUP");
    }
    private void room(long src, String code, String building, int unused, int locked, boolean present) {
        jdbc.update("INSERT dbo.phong_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,ma_phong_nguon,ma_giang_duong_nguon,co_khong_su_dung_nguon,co_khoa_nguon) VALUES(?,?,?,?,?,?,?)",
            src, UUID.randomUUID().toString(), present, code, building, unused, locked);
    }
    private void lock(String key, String room, LocalDate hf, LocalDate hu, LocalDate df, LocalDate du, int sat, int sun, int morning, int afternoon, int evening) {
        String code = key + run;
        jdbc.update("INSERT dbo.khoa_phong(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,ma_phieu_khoa_nguon,tu_ngay_nguon,den_ngay_nguon,co_khoa_thu_bay_nguon,co_khoa_chu_nhat_nguon) VALUES(?,?,1,?,?,?,?,?)", source, code, code, hf, hu, sat, sun);
        jdbc.update("INSERT dbo.chi_tiet_khoa_phong(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,ma_phieu_khoa_tham_chieu,tu_ngay_nguon,den_ngay_nguon,ma_phong_tham_chieu,co_khoa_sang_nguon,co_khoa_chieu_nguon,co_khoa_toi_nguon) VALUES(?,?,1,?,?,?,?,?,?,?)", source, code, code, df, du, room, morning, afternoon, evening);
    }
    private long meeting(String mode, String room, boolean published, int first, int last) {
        String key = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long assignment = id("INSERT shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc,phien_ban,trang_thai,ma_nguoi_tong_hop,ngay_tao,ngay_cap_nhat) VALUES(?,1,'NHAP','CV05',SYSUTCDATETIME(),SYSUTCDATETIME())", key);
        long faculty = id("INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,trang_thai,hieu_luc_tu,ma_nguoi_lap,ngay_tao,ngay_cap_nhat) VALUES(?,?,1,'NHAP',SYSUTCDATETIME(),'CV05',SYSUTCDATETIME(),SYSUTCDATETIME())", key, key);
        long teacherAssignment = id("INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ngay_tao,ngay_cap_nhat) VALUES(?,?,?,SYSUTCDATETIME(),SYSUTCDATETIME())", faculty, key, teacher);
        long round = id("INSERT shcn.shcn_dot_sinh_hoat(ma_hoc_ky,ten_dot,ma_danh_sach_phan_cong_tong_hop,trang_thai,ma_nguoi_tao,ngay_tao,ngay_cap_nhat) VALUES(?,N'CV05 synthetic',?,'NHAP','CV05',SYSUTCDATETIME(),SYSUTCDATETIME())", key, assignment);
        long audience = id("INSERT shcn.shcn_doi_tuong_ap_dung(ma_dot,loai_doi_tuong,ma_doi_tuong,hinh_thuc,tu_ngay,den_ngay,ngay_tao,ngay_cap_nhat) VALUES(?,'LOP',?,?,?, ?,SYSUTCDATETIME(),SYSUTCDATETIME())", round, key, mode, day, day);
        long result = id("INSERT shcn.shcn_lich_hop_lop(ma_dot,ma_phan_cong_khoa,ma_doi_tuong_ap_dung,ma_lop,ma_giao_vien,ma_khoa,hinh_thuc,ngay_hop,tiet_dau,tiet_cuoi,ma_phong,ma_dat_phong,trang_thai_xep_lich,ngay_tao,ngay_cap_nhat) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,'DA_XEP_LICH',SYSUTCDATETIME(),SYSUTCDATETIME())", round, teacherAssignment, audience, key, teacher, key, mode, day, first, last, room, room == null ? null : "LOCAL-SHCN-" + key);
        if (published) jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_PHAT_HANH',ma_nguoi_phat_hanh='CV05',ngay_phat_hanh=SYSUTCDATETIME() WHERE id=?", round);
        return result;
    }

    private static DataSource testDatabase() throws Exception {
        if (!Boolean.getBoolean("shcn.test.enabled")) throw new IllegalStateException("Explicit -Dshcn.test.enabled=true and CV-05 DB authorization required");
        String name = System.getenv("SHCN_CV05_TEST_DATABASE"), port = System.getenv("P00_SQL_PORT");
        if (name == null || !name.matches("ctsv_shcn_cv05_test_[A-Za-z0-9_]+")) throw new IllegalStateException("Separate owner-authorized SHCN_CV05_TEST_DATABASE required; DEV forbidden");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) throw new IllegalStateException("Verified P00_SQL_PORT required");
        var props = new Properties();
        props.setProperty("integratedSecurity", "true"); props.setProperty("encrypt", "true"); props.setProperty("trustServerCertificate", "true");
        var ds = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
            "jdbc:sqlserver://localhost:" + port + ";databaseName=" + name + ";connectRetryCount=0;loginTimeout=5;socketTimeout=30000", props);
        try (var connection = ds.getConnection(); var statement = connection.createStatement(); var row = statement.executeQuery("""
            SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
              (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_cv05_owner')
            FROM sys.databases WHERE database_id=DB_ID()
            """)) {
            if (!row.next() || !name.equals(row.getString(1)) || !"DEV2022".equals(row.getString(2))
                    || !Objects.equals(row.getString(3), row.getString(4)) || row.getInt(5) != 160
                    || !"Vietnamese_100_CI_AS_SC".equals(row.getString(6)) || !"SHCN-CV-05".equals(row.getString(7))) {
                throw new IllegalStateException("CV-05 test database target/owner/marker mismatch");
            }
        }
        Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        if (!Integer.valueOf(2).equals(new JdbcTemplate(ds).queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version IN ('78','107') AND success=1", Integer.class))) {
            throw new IllegalStateException("Authorized CV-05 DB must include V78 and V107 before running SQL IT");
        }
        return ds;
    }
}
