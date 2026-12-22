package pbl6.ctsv.drl.dto.dossier;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;

@JsonInclude(JsonInclude.Include.ALWAYS)
public final class DrlDossierResponse {
    private DrlDossierResponse() {}
    public record Meeting(String startedAt, String endedAt, String location, String content, String recommendations) {}
    public record Participants(String classLeaderName, String advisorName) {}
    public record AttendanceSummary(long studentCount, long presentCount, long excusedAbsentCount,
                                    long unexcusedAbsentCount, long unmarkedCount) {}
    public record MeetingDetail(String classRoundId, String classLockedAt, String dossierCreatedAt, String serverTime,
                                Meeting meeting, Participants participants, AttendanceSummary attendanceSummary,
                                List<String> allowedActions) {}
    public record AttendanceItem(String ballotId, String studentId, String studentCode, String studentName,
                                 AttendanceStatus attendanceStatus, List<String> allowedActions) {}
    public record Readiness(List<String> blockingReasons, List<String> missingMeetingFields, long unmarkedCount) {}
    public record File(String fileId, String fileName, String contentType, String size, String sha256, Integer pageCount,
                       List<String> allowedActions) {}
    public record Slot(String slotId, String signerRole, Integer page, Double x, Double y, Double width, Double height,
                       String state, List<String> allowedActions) {}
    public record Document(String documentId, String documentVersionId, String documentType, String title,
                           String layoutVersion, File file, List<Slot> signingSlots, List<String> allowedActions) {}
    public record DossierDetail(String classRoundId, String classLockedAt, String dossierCreatedAt, String serverTime,
                                Readiness readiness, String dataSnapshotSha256, List<Document> documents,
                                List<String> allowedActions) {}
    public record Generation(DossierDetail dossier, boolean created) {}
}
