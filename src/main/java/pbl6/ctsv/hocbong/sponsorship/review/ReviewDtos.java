package pbl6.ctsv.hocbong.sponsorship.review;
import java.util.List;
import com.fasterxml.jackson.databind.JsonNode;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos;
public final class ReviewDtos {
 public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-review-1+json";
 public record Precheck(int submissionNumber,String note,String actorId,String reviewedAt){}
 public record Appointment(String id,int submissionNumber,String scheduledAt,String location,String createdAt,String createdBy,String result,String note,String confirmedBy,String confirmedAt){}
 public record Candidate(String id,int version,String comparisonId,String outcome,String amount,String receivedYearTotal,String threshold,boolean waitingCouncil,String ledgerStatus,String note,String createdBy,String createdAt,JsonNode basis,JsonNode ledgerScope,JsonNode ledgerBasis){}
 public record Progress(String applicationId,int submissionNumber,String stage){}
 public record Capabilities(boolean canComplete,boolean canSchedule,boolean canCompare,boolean canPropose){}
 public record View(String applicationId,String etag,int submissionNumber,String stage,Precheck precheck,List<Appointment> appointments,List<Candidate> candidates,boolean candidateCurrent,Capabilities capabilities,boolean duplicateCheckAvailable){}
 public record StudentAppointment(String id,int submissionNumber,String scheduledAt,String location,boolean completed){}
 public record StudentView(String applicationId,int submissionNumber,String stage,List<StudentAppointment> appointments){}
 public record ManagedItem(ApplicationDtos.Item application,ApplicationDtos.Profile profile,Progress review,pbl6.ctsv.hocbong.sponsorship.application.ApplicationContextDtos.Academic academic){}
 public record NoticeCounts(String noticeId,String title,String academicYear,java.util.Map<String,Long> stageCounts){}
 public record Overview(String noticeId,String academicYear,java.util.Map<String,Long> stageCounts,List<NoticeCounts> scholarships){}
 public record Page(List<ManagedItem> items,int page,int size,long totalElements,java.util.Map<String,Long> stageCounts){}
 public record Receipt(String operation,String targetId,View view){}
 public record Written(View view,boolean replayed){}
 private ReviewDtos(){}
}
