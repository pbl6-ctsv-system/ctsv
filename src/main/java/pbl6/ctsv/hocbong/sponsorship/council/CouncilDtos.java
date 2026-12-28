package pbl6.ctsv.hocbong.sponsorship.council;
import java.util.List;
public final class CouncilDtos {
 public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-council-1+json",MANAGE="hocbong.taitro.decision.manage";
 public record Row(String applicationId,String studentId,String studentCode,String fullName,String className,String facultyName,String submissionId,String candidateId,String provisional,boolean waitingCouncil,String frozenAmount,boolean ready,String decision,String amount,String reason){}
 public record Revision(String id,int number,String createdAt,String confirmedAt,int count,String datasetHash){}
 public record View(String noticeId,String title,String academicYear,String etag,boolean withdrawalLocked,boolean canFreeze,boolean canSave,boolean canConfirm,boolean canExport,Revision current,List<Revision> history,List<Row> rows){}
 public record Summary(String noticeId,String title,String academicYear,Revision current,boolean canExport){}
 public record Page(View view,int page,int size,long total,long matched,long granted,String totalAmount){}
 public record Filter(int page,int size,String q,String decision,String provisional,String sort,String direction,boolean beforeMeeting){
  public Filter {
   if(q!=null&&q.length()>200)throw pbl6.ctsv.hocbong.exception.HocBongFailure.invalid("q");
   check("decision",decision,"CAP","KHONG_CAP");
   check("provisional",provisional,"NOT_READY","WAITING","SELECTED","REJECTED");
   check("sort",sort,"amount","decision","provisional");
   check("direction",direction,"asc","desc");
   if((sort==null)!=(direction==null))throw pbl6.ctsv.hocbong.exception.HocBongFailure.invalid("sort");
  }
  private static void check(String key,String value,String... allowed){
   if(value!=null&&!List.of(allowed).contains(value))throw pbl6.ctsv.hocbong.exception.HocBongFailure.invalid(key);
  }
 }
 public record Written(View view,boolean replayed){}
 public record Receipt(String operation,String noticeId,String revisionId,String hash){}
 private CouncilDtos(){}
}
