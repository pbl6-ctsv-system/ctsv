package pbl6.ctsv.shcn.lichhop.adapter;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.RoomAllocationPort;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

/** Read-only source/SHCN occupancy. Local handles have no state outside the caller's schedule TX. */
public final class JdbcLocalRoomAllocationAdapter implements RoomAllocationPort {
    private final JdbcTemplate jdbc;
    private final LichHopSchedulingProperties properties;
    private final String sourceCode;

    public JdbcLocalRoomAllocationAdapter(JdbcTemplate jdbc, LichHopSchedulingProperties properties,
            String sourceCode) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.sourceCode = sourceCode;
    }

    @Override
    public List<RoomInfo> loadActiveRooms() {
        long source = JdbcSchedulingSupport.source(jdbc, sourceCode);
        var rooms = jdbc.query("""
            SELECT DISTINCT ma_phong_nguon,ma_giang_duong_nguon FROM dbo.phong_hoc
            WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1
              AND ISNULL(co_khong_su_dung_nguon,0)<>1 AND ISNULL(co_khoa_nguon,0)<>1
              AND ma_phong_nguon IS NOT NULL
            """, (row, index) -> new RoomInfo(row.getString(1), row.getString(2),
                properties.buildingGroup(row.getString(2))), source);
        // Ambiguous source codes must not produce two candidate rooms for one persisted room code.
        var buildings = new HashMap<String, String>();
        for (var room : rooms) {
            if (buildings.containsKey(room.code())
                    && !Objects.equals(buildings.get(room.code()), room.building())) {
                throw new SchedulingDataFailure("SHCN_MA_PHONG_KHONG_DUY_NHAT",
                        "Mã phòng có nhiều giảng đường trong cùng nguồn.");
            }
            buildings.put(room.code(), room.building());
        }
        return rooms.stream()
                .filter(room -> room.priorityGroup() >= 0 && room.code() != null && !room.code().isBlank()
                        && room.code().length() <= 32)
                .distinct()
                .sorted(Comparator.comparingInt((RoomInfo room) -> properties.buildingOrder(room.building()))
                        .thenComparing(RoomInfo::code))
                .toList();
    }

    @Override
    public List<RoomBusyInterval> loadRoomBusyAndLockSlots(LocalDate from, LocalDate until) {
        JdbcSchedulingSupport.dates(from, until);
        long source = JdbcSchedulingSupport.source(jdbc, sourceCode);
        var result = new ArrayList<>(jdbc.query("""
            SELECT ma_phong_tham_chieu room_code,ngay_su_dung_nguon slot_date,
                   CONVERT(int,tiet_dau_nguon) first_period,CONVERT(int,tiet_cuoi_nguon) last_period
            FROM dbo.lich_su_dung_phong
            WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 AND ma_phong_tham_chieu IS NOT NULL
              AND ngay_su_dung_nguon BETWEEN ? AND ?
              AND ISNULL(co_an_nguon,0)<>1 AND ISNULL(co_ngay_le_nguon,0)<>1
              AND ISNULL(co_hoc_truc_tuyen_nguon,0)<>1
            """, (row, index) -> {
            var periods = JdbcSchedulingSupport.periods(row, properties.getMaxPeriodsPerDay());
            return periods == null ? null
                    : new RoomBusyInterval(row.getString("room_code"),
                            row.getObject("slot_date", LocalDate.class), periods, null);
        }, source, from, until));
        var locks = jdbc.query(
                """
            SELECT ct.ma_phong_tham_chieu,kp.tu_ngay_nguon header_from,kp.den_ngay_nguon header_until,
                   ct.tu_ngay_nguon detail_from,ct.den_ngay_nguon detail_until,
                   kp.co_khoa_thu_bay_nguon,kp.co_khoa_chu_nhat_nguon,
                   ct.co_khoa_sang_nguon,ct.co_khoa_chieu_nguon,ct.co_khoa_toi_nguon
            FROM dbo.chi_tiet_khoa_phong ct JOIN dbo.khoa_phong kp
              ON kp.he_thong_nguon_id=ct.he_thong_nguon_id
             AND kp.ma_phieu_khoa_nguon COLLATE Latin1_General_100_BIN2=ct.ma_phieu_khoa_tham_chieu COLLATE Latin1_General_100_BIN2
            WHERE ct.he_thong_nguon_id=? AND ct.dang_hien_dien_nguon=1 AND kp.dang_hien_dien_nguon=1
              AND kp.tu_ngay_nguon<=? AND kp.den_ngay_nguon>=?
              AND ct.tu_ngay_nguon<=? AND ct.den_ngay_nguon>=?
            """,
                (row, index) -> RoomLockRules.expand(row.getString("ma_phong_tham_chieu"),
                        row.getObject("header_from", LocalDate.class),
                        row.getObject("header_until", LocalDate.class),
                        row.getObject("detail_from", LocalDate.class),
                        row.getObject("detail_until", LocalDate.class), from, until,
                        row.getInt("co_khoa_thu_bay_nguon") == 1, row.getInt("co_khoa_chu_nhat_nguon") == 1,
                        row.getInt("co_khoa_sang_nguon") == 1, row.getInt("co_khoa_chieu_nguon") == 1,
                        row.getInt("co_khoa_toi_nguon") == 1, properties),
                source, until, from, until, from);
        locks.forEach(result::addAll);
        result.addAll(jdbc.query("""
            SELECT l.ma_phong room_code,l.ngay_hop slot_date,
                   CONVERT(int,l.tiet_dau) first_period,CONVERT(int,l.tiet_cuoi) last_period,l.id meeting_id
            FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_dot_sinh_hoat d ON d.id=l.ma_dot
            WHERE l.trang_thai_xep_lich='DA_XEP_LICH' AND l.hinh_thuc='OFFLINE'
              AND l.ma_phong IS NOT NULL AND l.ngay_hop BETWEEN ? AND ?
            """, (row, index) -> {
            var periods = JdbcSchedulingSupport.periods(row, properties.getMaxPeriodsPerDay());
            return periods == null ? null
                    : new RoomBusyInterval(row.getString("room_code"),
                            row.getObject("slot_date", LocalDate.class), periods, row.getLong("meeting_id"));
        }, from, until));
        return result.stream().filter(Objects::nonNull).distinct().toList();
    }

    @Override
    public RoomReservation reserveRoom(long roundId, long meetingId, String roomCode, LocalDate date,
            PeriodSlot periods) {
        JdbcSchedulingSupport.transaction();
        JdbcSchedulingSupport.code(roomCode, 32);
        Objects.requireNonNull(date);
        if (!properties.isWithinSession(periods))
            throw new IllegalArgumentException("Meeting periods must fit one session");
        return new RoomReservation("LOCAL-SHCN-" + roundId + "-" + meetingId + "-" + UUID.randomUUID(), roundId,
                meetingId, roomCode, date, periods);
    }

    @Override
    public void releaseReservation(RoomReservation reservation) {
        JdbcSchedulingSupport.transaction();
        Objects.requireNonNull(reservation);
        if (!reservation.reference().startsWith("LOCAL-SHCN-"))
            throw new IllegalArgumentException("Not a local SHCN reservation");
        // No remote resource exists. CV-06 clears/replaces the persisted handle with its schedule.
    }
}
