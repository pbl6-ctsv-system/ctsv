package pbl6.ctsv.drl.repository.dossier;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceChange;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Meeting;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.shared.audit.AuditWriter;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Document;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** DRL-owned meeting, attendance and immutable document links. No Shared table access. */
public final class DrlDossierRepository {
    public static final String SIGNING_ADAPTER = "ctsv-drl-b5h-v1";

    public record State(long classRoundId, Long representativeId, Instant createdAt, Instant submittedToFacultyAt,
                        Instant facultySignedAt, Instant ctsvConfirmedAt) {}
    public record Ballot(long id, long studentId, Long trainingClassId, boolean selfConfirmed, boolean classConfirmed,
                         String total, String source, AttendanceStatus attendance) {}
    public record Link(int type, long versionId, String layoutVersion) {}
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlDossierRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public State state(long classRoundId) {
        return jdbc.queryForObject("""
                SELECT l.ID,k.DaiDienKhoaID,l.NgayLapHoSo,l.NgayGuiKhoa,l.NgayKhoaKy,l.NgayXNCTSV
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE l.ID=?
                """, (rs, index) -> new State(rs.getLong("ID"), rs.getObject("DaiDienKhoaID", Long.class),
                time(rs, "NgayLapHoSo"), time(rs, "NgayGuiKhoa"), time(rs, "NgayKhoaKy"), time(rs, "NgayXNCTSV")), classRoundId);
    }

    public Meeting meeting(long classRoundId) {
        return jdbc.query("""
                SELECT BatDauHop,KetThucHop,DiaDiem,NoiDung,KienNghi FROM dbo.RLHopLop WHERE LopDotID=?
                """, (rs, index) -> new Meeting(time(rs, "BatDauHop"), time(rs, "KetThucHop"), rs.getString("DiaDiem"),
                rs.getString("NoiDung"), rs.getString("KienNghi")), classRoundId).stream().findFirst().orElse(Meeting.EMPTY);
    }

    public List<Ballot> ballots(long classRoundId) {
        return jdbc.query("""
                SELECT ID,SinhVienID,LopDaoTaoID,XacNhanSV,XacNhanLop,TongDiemLopChot,NguonDiemLopChot,ThamDuHop
                FROM dbo.RLPhieu WHERE LopDotID=? ORDER BY ID
                """, (rs, index) -> new Ballot(rs.getLong("ID"), rs.getLong("SinhVienID"),
                rs.getObject("LopDaoTaoID", Long.class), rs.getBoolean("XacNhanSV"), rs.getBoolean("XacNhanLop"),
                rs.getBigDecimal("TongDiemLopChot") == null ? null
                        : rs.getBigDecimal("TongDiemLopChot").setScale(1).toPlainString(),
                rs.getString("NguonDiemLopChot"), AttendanceStatus.fromDatabase(rs.getObject("ThamDuHop", Integer.class))),
                classRoundId);
    }

    public List<Link> links(long classRoundId) {
        return jdbc.query("""
                SELECT LoaiVanBan,PhienBanVanBanID,LayoutVersion FROM dbo.RLVanBanKy WHERE LopDotID=? ORDER BY LoaiVanBan
                """, (rs, index) -> new Link(rs.getInt(1), rs.getLong(2), rs.getString(3)), classRoundId);
    }

    public Optional<Long> classForVersion(long versionId) {
        return jdbc.queryForList("SELECT LopDotID FROM dbo.RLVanBanKy WHERE PhienBanVanBanID=?", Long.class, versionId)
                .stream().findFirst();
    }

    /** Resolve the chain under the class lock. Slot order and CA clocks do not determine the latest output. */
    public Document current(ManagedDocuments documents, Document original) {
        if (original.requestId() == null) {
            return original;
        }
        record Step(long slot, int sequence, long call, long receipt, long result, String state) {}
        var steps = jdbc.query("""
                SELECT BuocKyID,ThuTuBanKy,LanKyID,BienNhanKyID,KetQuaTepID,TrangThai
                FROM dbo.RLLenhKy WHERE YeuCauKyID=? AND (TrangThai='SIGNED' OR KetThuc IS NULL)
                ORDER BY ThuTuBanKy
                """, (rs, i) -> new Step(rs.getLong(1), rs.getInt(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getString(6)), original.requestId());
        Document current = original;
        Step open = null;
        int signed = 0;
        for (Step step : steps) {
            var slot = original.slots().stream().filter(s -> s.id() == step.slot()).findFirst()
                    .orElseThrow(DrlDossierRepository::brokenChain);
            if ("SIGNED".equals(step.state())) {
                if (!"signed".equals(slot.state()) || step.sequence() != ++signed) {
                    throw brokenChain();
                }
                current = documents.signedOutput("DRL", current, step.slot(), step.call(), step.receipt(), step.result());
            } else {
                if ("signed".equals(slot.state()) || open != null) {
                    throw brokenChain();
                }
                open = step;
            }
        }
        if (original.slots().stream().filter(s -> "signed".equals(s.state())).count() != signed) {
            throw brokenChain();
        }
        if (open == null) {
            return current;
        }
        Step active = open;
        var slots = current.slots().stream().map(slot -> slot.id() != active.slot() ? slot : new Slot(
                slot.id(), slot.position(), slot.role(), slot.userId(), slot.staffId(), slot.page(),
                slot.x(), slot.y(), slot.width(), slot.height(), active.state())).toList();
        return new Document(current.documentId(), current.versionId(), current.requestId(), current.type(),
                current.title(), current.fileId(), current.fileName(), current.size(), current.sha256(),
                current.pageCount(), current.snapshotSha256(), slots);
    }

    private static ManagedDocuments.Problem brokenChain() {
        return new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
    }

    public void saveMeeting(long classRoundId, Meeting old, Meeting next, long actor) {
        if (old.equals(next)) {
            return;
        }
        int changed = jdbc.update("""
                UPDATE dbo.RLHopLop SET BatDauHop=CONVERT(datetimeoffset(7),?),KetThucHop=CONVERT(datetimeoffset(7),?),
                    DiaDiem=?,NoiDung=?,KienNghi=? WHERE LopDotID=?
                """, DrlWire.wire(next.startedAt()), DrlWire.wire(next.endedAt()), next.location(), next.content(),
                next.recommendations(), classRoundId);
        if (changed == 0) {
            jdbc.update("""
                    INSERT dbo.RLHopLop(LopDotID,BatDauHop,KetThucHop,DiaDiem,NoiDung,KienNghi)
                    VALUES(?,CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?),?,?,?)
                    """, classRoundId, DrlWire.wire(next.startedAt()), DrlWire.wire(next.endedAt()), next.location(),
                    next.content(), next.recommendations());
        }
        append(actor, classRoundId, null, "DRL_MEETING_SAVED", Map.of());
    }

    public void saveAttendance(long classRoundId, List<AttendanceChange> changes, Map<Long, Ballot> old, long actor) {
        var details = new LinkedHashMap<String, String>();
        for (AttendanceChange change : changes.stream().sorted(java.util.Comparator.comparingLong(AttendanceChange::ballotId)).toList()) {
            Ballot previous = old.get(change.ballotId());
            if (previous.attendance() == change.attendanceStatus()) {
                continue;
            }
            jdbc.queryForList("SELECT ID FROM dbo.RLPhieu WITH(XLOCK,HOLDLOCK,INDEX(PK_RLPhieu)) WHERE ID=? AND LopDotID=?",
                    Long.class, change.ballotId(), classRoundId);
            DrlSqlSupport.requireWrite(jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop=? WHERE ID=? AND LopDotID=?",
                    change.attendanceStatus() == null ? null : change.attendanceStatus().ordinal(),
                    change.ballotId(), classRoundId), "Attendance row changed while locked");
            details.put(Long.toString(change.ballotId()), previous.attendance() + " -> " + change.attendanceStatus());
        }
        if (!details.isEmpty()) {
            append(actor, classRoundId, null, "DRL_ATTENDANCE_SAVED", details);
        }
    }

    public void prepare(long classRoundId, long actor, UUID generation, UUID minutes, UUID summary, String hash, String layout) {
        append(actor, classRoundId, generation, "DRL_DOSSIER_PREPARED", Map.of("minutesUploadOperationId", minutes.toString(),
                "summaryUploadOperationId", summary.toString(), "dataSnapshotSha256", hash, "layoutVersion", layout));
    }

    public void complete(long classRoundId, long actor, UUID generation, List<Link> links, Instant now) {
        for (Link link : links) {
            jdbc.update("INSERT dbo.RLVanBanKy(LopDotID,LoaiVanBan,PhienBanVanBanID,LayoutVersion) VALUES(?,?,?,?)",
                    classRoundId, link.type(), link.versionId(), link.layoutVersion());
        }
        append(actor, classRoundId, generation, "DRL_DOSSIER_CREATED",
                Map.of("documentVersionIds", links.stream().map(link -> Long.toString(link.versionId()))
                        .collect(java.util.stream.Collectors.joining(","))));
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLLopDot SET NgayLapHoSo=CONVERT(datetimeoffset(7),?) WHERE ID=? AND NgayLapHoSo IS NULL
                """, DrlWire.wire(now), classRoundId), "Dossier was already completed");
    }

    private void append(long actor, long classRoundId, UUID generation, String action, Map<String, String> details) {
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, generation,
                action, "RLLopDot", Long.toString(classRoundId), null, details));
    }

    private static Instant time(ResultSet rs, String field) throws SQLException {
        var value = rs.getObject(field, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
