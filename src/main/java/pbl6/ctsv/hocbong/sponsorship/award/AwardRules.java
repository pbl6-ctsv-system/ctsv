package pbl6.ctsv.hocbong.sponsorship.award;

import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

public final class AwardRules {
 private static final BigDecimal MAX=new BigDecimal("9999999999999999999");
 public static String total(List<AwardLedgerDtos.Entry> entries){
  var originals=new HashSet<String>();var groups=new HashMap<String,BigDecimal>();
  for(var entry:entries)if(entry.adjustmentForId()==null)originals.add(entry.id());
  for(var entry:entries){String parent=entry.adjustmentForId()==null?entry.id():entry.adjustmentForId();
   if(!originals.contains(parent))throw new HocBongFailure(409,"LEDGER_INTEGRITY_FAILED");
   groups.merge(parent,new BigDecimal(entry.amount()),BigDecimal::add);
  }
  BigDecimal sum=BigDecimal.ZERO;
  for(var amount:groups.values()){if(amount.signum()<0)throw new HocBongFailure(409,"LEDGER_INTEGRITY_FAILED");sum=sum.add(amount);}
  if(sum.compareTo(MAX)>0)throw new HocBongFailure(409,"LEDGER_AMOUNT_OVERFLOW");
  return sum.toPlainString();
 }
 public static boolean waitingCouncil(String outcome,String total,String threshold){
  return outcome.equals("CHO_HOI_DONG")||outcome.equals("TRUNG_TUYEN")&&new BigDecimal(total).compareTo(new BigDecimal(threshold))>=0;
 }
 public static String yearFilter(String year){
  if(year==null)return null;
  if(!year.matches("[0-9]{4}-[0-9]{4}"))throw HocBongFailure.invalid("academicYear");
  int first=Integer.parseInt(year.substring(0,4)),last=Integer.parseInt(year.substring(5));
  if(first<1||last!=first+1)throw HocBongFailure.invalid("academicYear");return year;
 }
 private AwardRules(){}
}
