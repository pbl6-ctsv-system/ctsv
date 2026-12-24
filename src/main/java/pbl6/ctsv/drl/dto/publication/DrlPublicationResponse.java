package pbl6.ctsv.drl.dto.publication;

import java.util.List;

public final class DrlPublicationResponse {
    private DrlPublicationResponse() {}

    public record Progress(String roundId, boolean published, long classCount, long sentCount, long signedCount,
                           long confirmedCount, long facultyCount, long completedFacultyCount, long ballotCount,
                           long validResultCount, List<String> allowedActions) {}

    public record Receipt(String roundId, boolean published, String resultRevision, List<String> allowedActions) {}
}
