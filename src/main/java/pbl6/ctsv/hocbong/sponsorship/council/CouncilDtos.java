package pbl6.ctsv.hocbong.sponsorship.council;
import java.util.List;
public final class CouncilDtos {
 public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-council-1+json",MANAGE="hocbong.taitro.decision.manage";
 public record Row(String applicationId,String studentId,String studentCode,String fullName,String className,String facultyName,String submissionId,String candidateId,String provisional,boolean waitingCouncil,String frozenAmount,boolean ready,String decision,String amount,String reason){}
 public record Revision(String id,int number,String createdAt,String confirmedAt,int count,String datasetHash){}
 public record View(String noticeId,String title,String academicYear,String etag,boolean withdrawalLocked,boolean canFreeze,boolean canSave,boolean canConfirm,boolean canExport,Revision current,List<Revision> history,List<Row> rows){}
 public record Written(View view,boolean replayed){}
 public record Receipt(String operation,String noticeId,String revisionId,String hash){}
 private CouncilDtos(){}
}
