package pbl6.ctsv.shcn.thongbaodot.reference;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.Schedule;
public interface ThongBaoDotReferencePort {
 record Actor(long userId,String accountId,boolean read,boolean prepare,boolean submit,boolean scheduleRead,boolean approveSign){
  public Actor(long userId,String accountId,boolean read,boolean prepare,boolean submit,boolean scheduleRead){this(userId,accountId,read,prepare,submit,scheduleRead,false);}
 }
 Actor permissions(FoundationAccess.Identity identity);
 Schedule schedule(long dot);
}
