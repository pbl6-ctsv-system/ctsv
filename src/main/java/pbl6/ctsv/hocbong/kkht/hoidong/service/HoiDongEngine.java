package pbl6.ctsv.hocbong.kkht.hoidong.service;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.ThayDoi;

/** Pure final-money selection. No classification recalculation, source writes or grant effectivity. */
public final class HoiDongEngine {
 public record Nguoi(long id,long studentId,long semesterId,long groupId,String level,BigDecimal amount){}
 public record Dong(long resultId,long studentId,long semesterId,long groupId,String autoLevel,BigDecimal autoAmount,String decision,BigDecimal finalAmount,String reason){}
 public record KetQua(List<Dong> rows,List<Long> affectedAdjustmentResultIds){public KetQua{rows=List.copyOf(rows);affectedAdjustmentResultIds=List.copyOf(affectedAdjustmentResultIds);}}
 public static KetQua lap(List<Nguoi> people,List<Dong> previous,Set<Long> selected,List<ThayDoi> changes){
  var eligible=new HashSet<Long>();for(var p:people)if(p.id()<1||!eligible.add(p.id())||p.amount()!=null&&(p.amount().signum()<0||p.amount().scale()>0||p.amount().precision()>38)||!Set.of("A","B","C").contains(p.level()))throw corrupt();
  if(!eligible.containsAll(selected))throw invalid();var base=new HashMap<Long,Dong>();for(var row:previous)if(base.put(row.resultId(),row)!=null)throw corrupt();
  if(!previous.isEmpty()&&!base.keySet().equals(eligible))throw corrupt();var edits=new HashMap<Long,ThayDoi>();
  for(var c:changes)if(!eligible.contains(c.resultId())||edits.put(c.resultId(),c)!=null||c.finalAmount()!=null&&(!selected.contains(c.resultId())||c.finalAmount().signum()<0||c.finalAmount().scale()>0||c.finalAmount().precision()>38))throw invalid();
  var result=new ArrayList<Dong>();var affected=new ArrayList<Long>();
  for(var p:people){var prior=base.get(p.id());var edit=edits.get(p.id());boolean grant=selected.contains(p.id());String decision=grant?"CAP":"KHONG_CAP";
   BigDecimal amount=grant?(prior!=null&&prior.decision().equals("CAP")?prior.finalAmount():p.amount()):BigDecimal.ZERO;
   String reason=prior!=null&&prior.decision().equals(decision)?prior.reason():null;
   if(edit!=null){if(edit.finalAmount()!=null)amount=edit.finalAmount();if(edit.reasonProvided())reason=edit.reason();}
   if(grant&&amount==null)throw new HocBongFailure(409,"COUNCIL_AMOUNT_REQUIRED");
   if(grant&&(p.amount()==null||amount.compareTo(p.amount())!=0)&&(reason==null||reason.isBlank()))throw invalid();
   if(prior!=null&&prior.decision().equals("CAP")&&(p.amount()==null||prior.finalAmount().compareTo(p.amount())!=0)&&!grant)affected.add(p.id());
   result.add(new Dong(p.id(),p.studentId(),p.semesterId(),p.groupId(),p.level(),p.amount(),decision,amount,reason));
  }return new KetQua(result,affected);
 }
 private static HocBongFailure invalid(){return HocBongFailure.invalid("changes");}
 private static HocBongFailure corrupt(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
 private HoiDongEngine(){}
}
