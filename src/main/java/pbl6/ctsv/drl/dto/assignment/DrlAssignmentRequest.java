package pbl6.ctsv.drl.dto.assignment;

public final class DrlAssignmentRequest {
    private DrlAssignmentRequest() {}

    public record ClassroomInput(Long leaderStudentId, Long advisorStaffId, String reason) {}
    public record FacultyInput(Long representativeStaffId, String reason) {}
}
