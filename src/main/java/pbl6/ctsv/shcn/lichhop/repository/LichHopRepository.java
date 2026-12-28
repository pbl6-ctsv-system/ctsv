package pbl6.ctsv.shcn.lichhop.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import pbl6.ctsv.shcn.lichhop.engine.LichHopSchedulerEngine.*;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.PeriodSlot;

/** Native bulk/CAS operations retain SQL Server rowversion and trigger semantics. */
public class LichHopRepository {
    public record Row(long id, long roundId, String classCode, String className, String faculty,
            String facultyName, String teacher, String teacherName, String mode, LocalDate from,
            LocalDate until, LocalDate date, Integer first, Integer last, String room, String reservation,
            String state, String request, String error, byte[] version) {
        public Row {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }

        public Meeting candidate(LocalDate expandedFrom, LocalDate expandedUntil) {
            return new Meeting(id, classCode, teacher, mode, expandedFrom == null ? from : expandedFrom,
                    expandedUntil == null ? until : expandedUntil);
        }

        public PeriodSlot periods() {
            return first == null || last == null ? null : new PeriodSlot(first, last);
        }

        public MeetingDTO dto(int priorityFirst, int priorityLast) {
            boolean done = "DA_XEP_LICH".equals(state);
            return new MeetingDTO(Long.toString(id), classCode, className, faculty, facultyName, teacher,
                    teacherName, mode, from, until, date, first, last, room,
                    done ? "ONLINE".equals(mode) ? "Trực tuyến / Ms Teams" : room : null, state,
                    done && (first != priorityFirst || last != priorityLast),
                    done && (date.isBefore(from) || date.isAfter(until)), error,
                    Base64.getEncoder().encodeToString(version));
        }
    }

    public record Page(List<Row> rows, long total) {
    }

    public record Pending(long roundId, String request) {
    }

    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public LichHopRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        this.em = em;
        this.jdbc = jdbc;
        this.json = json;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Schedule repository requires transaction");
    }

    public void globalLock(int timeoutMs) {
        tx();
        em.flush();
        Integer result = jdbc.queryForObject(
                """
            DECLARE @result int;
            EXEC @result=sys.sp_getapplock @Resource=N'SHCN_SCHEDULING_GLOBAL',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=?;
            SELECT @result
            """,
                Integer.class, timeoutMs);
        if (result == null || result < 0)
            throw new LichHopFailure(409, "SHCN_DANG_XEP_LICH");
    }

    private static final String COLUMNS = """
        SELECT l.*,a.tu_ngay,a.den_ngay,c.ten class_name,f.ten faculty_name,g.ho_ten teacher_name
        """;
    private static final String FROM = """
         FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_doi_tuong_ap_dung a ON a.id=l.ma_doi_tuong_ap_dung
         LEFT JOIN dbo.lop_sinh_hoat c ON c.ma=l.ma_lop COLLATE Latin1_General_100_BIN2 AND c.he_thong_nguon_id=? AND c.dang_hien_dien_nguon=1
         LEFT JOIN dbo.don_vi f ON f.ma=l.ma_khoa COLLATE Latin1_General_100_BIN2 AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
         LEFT JOIN dbo.can_bo g ON g.ma_cb=l.ma_giao_vien COLLATE Latin1_General_100_BIN2 AND g.he_thong_nguon_id=?
         WHERE l.ma_dot=?
        """;
    private static final RowMapper<Row> MAPPER = (r, n) -> new Row(r.getLong("id"), r.getLong("ma_dot"),
            r.getString("ma_lop"), r.getString("class_name"), r.getString("ma_khoa"),
            r.getString("faculty_name"), r.getString("ma_giao_vien"), r.getString("teacher_name"),
            r.getString("hinh_thuc"), r.getObject("tu_ngay", LocalDate.class),
            r.getObject("den_ngay", LocalDate.class), r.getObject("ngay_hop", LocalDate.class),
            r.getObject("tiet_dau") == null ? null : r.getInt("tiet_dau"),
            r.getObject("tiet_cuoi") == null ? null : r.getInt("tiet_cuoi"), r.getString("ma_phong"),
            r.getString("ma_dat_phong"), r.getString("trang_thai_xep_lich"), r.getString("ma_yeu_cau_xep_lich"),
            r.getString("loi_xep_lich"), r.getBytes("phien_ban_ghi"));

    public List<Row> rows(long round, long source) {
        tx();
        return jdbc.query(COLUMNS + FROM + " ORDER BY l.id", MAPPER, source, source, source, round);
    }

    /** Hydrate only the authorized page selected by the participant portal; recheck publication here. */
    public List<Row> publishedRows(Collection<Long> ids, long source) {
        tx();
        if (ids.isEmpty())
            return List.of();
        if (ids.size() > 100)
            throw new IllegalArgumentException("Published schedule page exceeds 100 rows");
        final String payload;
        try {
            payload = json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        String query = COLUMNS + FROM.replace("WHERE l.ma_dot=?",
                "WHERE EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) WHERE d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH')");
        return jdbc.query(query
                + " AND EXISTS(SELECT 1 FROM OPENJSON(?) page_ids WHERE TRY_CONVERT(bigint,page_ids.[value])=l.id) ORDER BY l.id",
                MAPPER, source, source, source, payload);
    }

    public Row row(long round, long id, long source) {
        tx();
        var rows = jdbc.query(COLUMNS + FROM + " AND l.id=?", MAPPER, source, source, source, round, id);
        if (rows.size() != 1)
            throw new LichHopFailure(404, "NOT_FOUND");
        return rows.getFirst();
    }

    public Page page(long round, long source, int priorityFirst, int priorityLast, Query q) {
        tx();
        var sql = new StringBuilder(FROM);
        var args = new ArrayList<Object>(List.of(source, source, source, round));
        if (q.khoa() != null) {
            sql.append(" AND l.ma_khoa=?");
            args.add(q.khoa());
        }
        if (q.mode() != null) {
            sql.append(" AND l.hinh_thuc=?");
            args.add(q.mode());
        }
        if (q.state() != null) {
            sql.append(" AND l.trang_thai_xep_lich=?");
            args.add(q.state());
        }
        if (q.outside() != null) {
            sql.append(
                    " AND CASE WHEN l.trang_thai_xep_lich='DA_XEP_LICH' AND (l.tiet_dau<>? OR l.tiet_cuoi<>?) THEN 1 ELSE 0 END=?");
            args.add(priorityFirst);
            args.add(priorityLast);
            args.add(q.outside() ? 1 : 0);
        }
        if (!q.search().isEmpty()) {
            sql.append(
                    " AND (CHARINDEX(?,l.ma_lop)>0 OR CHARINDEX(?,l.ma_giao_vien)>0 OR CHARINDEX(?,COALESCE(c.ten,N''))>0 OR CHARINDEX(?,COALESCE(g.ho_ten,N''))>0)");
            for (int i = 0; i < 4; i++)
                args.add(q.search());
        }
        long total = Objects
                .requireNonNull(jdbc.queryForObject("SELECT COUNT_BIG(*)" + sql, Long.class, args.toArray()));
        String sort = switch (q.sort()) {
        case "maLop" -> "l.ma_lop";
        case "maKhoa" -> "l.ma_khoa";
        case "maGiaoVien" -> "l.ma_giao_vien";
        case "ngayHop" -> "l.ngay_hop";
        case "trangThaiXepLich" -> "l.trang_thai_xep_lich";
        default -> "l.id";
        };
        args.add(q.offset());
        args.add(q.size());
        return new Page(jdbc.query(
                COLUMNS + sql + " ORDER BY " + sort + (q.descending() ? " DESC" : " ASC")
                        + ("l.id".equals(sort) ? "" : ",l.id ASC") + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                MAPPER, args.toArray()), total);
    }

    public Statistics statistics(long round, int first, int last) {
        tx();
        return jdbc.queryForObject(
                """
            SELECT COUNT_BIG(*) total,
              COALESCE(SUM(CASE WHEN trang_thai_xep_lich='DA_XEP_LICH' THEN CONVERT(bigint,1) ELSE 0 END),0) done,
              COALESCE(SUM(CASE WHEN trang_thai_xep_lich='LOI_XEP_LICH' THEN CONVERT(bigint,1) ELSE 0 END),0) errors,
              COALESCE(SUM(CASE WHEN trang_thai_xep_lich='CHUA_XEP_LICH' THEN CONVERT(bigint,1) ELSE 0 END),0) pending,
              COALESCE(SUM(CASE WHEN trang_thai_xep_lich='DANG_XEP_LICH' THEN CONVERT(bigint,1) ELSE 0 END),0) running,
              COALESCE(SUM(CASE WHEN trang_thai_xep_lich='DA_XEP_LICH' AND (tiet_dau<>? OR tiet_cuoi<>?) THEN CONVERT(bigint,1) ELSE 0 END),0) outside,
              COALESCE(SUM(CASE WHEN hinh_thuc='OFFLINE' THEN CONVERT(bigint,1) ELSE 0 END),0) offline
            FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?
            """,
                (r, n) -> new Statistics(r.getLong("total"), r.getLong("done"), r.getLong("errors"),
                        r.getLong("pending"), r.getLong("running"), r.getLong("outside"), r.getLong("offline"),
                        r.getLong("total") - r.getLong("offline")),
                first, last, round);
    }

    public void begin(long round, List<Long> ids, String request, OffsetDateTime now) {
        tx();
        em.flush();
        String payload;
        try {
            payload = json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        int changed = jdbc.update(
                """
            UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='DANG_XEP_LICH',ma_yeu_cau_xep_lich=?,ngay_hop=NULL,tiet_dau=NULL,tiet_cuoi=NULL,ma_phong=NULL,ma_dat_phong=NULL,loi_xep_lich=NULL,ngay_cap_nhat=?
            WHERE ma_dot=? AND id IN(SELECT CONVERT(bigint,[value]) FROM OPENJSON(?)) AND trang_thai_xep_lich<>'DANG_XEP_LICH'
            """,
                request, now, round, payload);
        if (changed != ids.size())
            throw new LichHopFailure(409, "VERSION_CONFLICT");
        em.clear();
    }

    public void complete(long round, Allocation allocation, String reservation, String request,
            OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                """
            UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich=?,ngay_hop=?,tiet_dau=?,tiet_cuoi=?,ma_phong=?,ma_dat_phong=?,loi_xep_lich=?,ngay_cap_nhat=?
            WHERE id=? AND ma_dot=? AND ma_yeu_cau_xep_lich=? AND trang_thai_xep_lich='DANG_XEP_LICH'
            """,
                allocation.error() == null ? "DA_XEP_LICH" : "LOI_XEP_LICH", allocation.date(),
                allocation.periods() == null ? null : allocation.periods().firstPeriod(),
                allocation.periods() == null ? null : allocation.periods().lastPeriod(), allocation.roomCode(),
                reservation, allocation.error(), now, allocation.meetingId(), round, request);
        if (changed != 1)
            throw new LichHopFailure(409, "VERSION_CONFLICT");
        em.clear();
    }

    public void manual(long round, long id, Manual command, String reservation, OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                """
            UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='DA_XEP_LICH',ngay_hop=?,tiet_dau=?,tiet_cuoi=?,ma_phong=?,ma_dat_phong=?,ma_yeu_cau_xep_lich=NULL,loi_xep_lich=NULL,ngay_cap_nhat=?
            WHERE id=? AND ma_dot=? AND phien_ban_ghi=? AND trang_thai_xep_lich<>'DANG_XEP_LICH'
            """,
                command.date(), command.first(), command.last(), command.room(), reservation, now, id, round,
                command.expectedVersion());
        if (changed != 1)
            throw new LichHopFailure(409, "VERSION_CONFLICT");
        em.clear();
    }

    public int failRequest(long round, String request, String reason, OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                "UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='LOI_XEP_LICH',loi_xep_lich=?,ngay_cap_nhat=? WHERE ma_dot=? AND (ma_yeu_cau_xep_lich=? OR(ma_yeu_cau_xep_lich IS NULL AND ? IS NULL)) AND trang_thai_xep_lich='DANG_XEP_LICH'",
                reason, now, round, request, request);
        em.clear();
        return changed;
    }

    public List<Pending> staleRequests(OffsetDateTime cutoff) {
        tx();
        return jdbc.query(
                "SELECT DISTINCT l.ma_dot,l.ma_yeu_cau_xep_lich FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_dot_sinh_hoat d ON d.id=l.ma_dot WHERE l.trang_thai_xep_lich='DANG_XEP_LICH' AND l.ngay_cap_nhat<? AND d.trang_thai IN('NHAP','BI_TRA_LAI') ORDER BY l.ma_dot",
                (r, n) -> new Pending(r.getLong(1), r.getString(2)), cutoff);
    }

    public void audit(Long actor, String action, long round, String request) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,thoi_diem_tao) VALUES(?,?,?,?,N'shcn_dot_sinh_hoat',?,?,SYSUTCDATETIME())",
                UUID.randomUUID().toString(), actor == null ? "system" : "user", actor, action,
                Long.toString(round), request);
    }
}
