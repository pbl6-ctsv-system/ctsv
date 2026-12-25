package pbl6.ctsv.drl.dto.signing;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.ALWAYS)
public final class DrlSigningResponse {
    private DrlSigningResponse() {}
    public record File(String fileId, String fileName, String contentType, String size, String sha256,
                       Integer pageCount, List<String> allowedActions) {}
    public record Slot(String slotId, String signerRole, Integer page, Double x, Double y, Double width, Double height,
                       String state, List<String> allowedActions, String assignedName, String signedBy, String signedAt) {}
    public record ActiveAttempt(String attemptId, String slotId, String phase, String state) {}
    public record SigningDocument(String classRoundId, String documentId, String documentVersionId, String documentType,
                                  String title, String layoutVersion, String provider, File file, List<Slot> signingSlots,
                                  List<String> allowedActions, ActiveAttempt activeAttempt, String signingEmail) {}
    public record SignResult(String attemptId, String documentId, String slotId, String state) {}
    public record FacultyDossierRow(String roundId, String roundCode, String classRoundId, String classCode,
                                    String className, String submittedToFacultyAt, String facultySignedAt,
                                    String minutesDocumentId, String summaryDocumentId, List<String> allowedActions) {}
    public record FacultyDossierCollection(List<FacultyDossierRow> items, pbl6.ctsv.drl.dto.DrlPaging page,
                                           List<String> allowedActions, Map<String,Object> meta) {}
}
