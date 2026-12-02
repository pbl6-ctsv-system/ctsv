package pbl6.ctsv.mghp.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Suggestions only; no entitlement calculation or payment state. */
final class BackpayRules {
 private BackpayRules(){}
 static String reason(LocalDate sourceStart,LocalDate periodStart,BigDecimal paid,BigDecimal rate,boolean valid,boolean claimed){
  if(sourceStart==null||periodStart==null)return "source_unverified";
  if(!periodStart.isBefore(sourceStart))return "source_period_or_later";
  if(!valid||paid==null||paid.signum()<0)return "source_unverified";
  if(rate!=null&&rate.signum()>0)return "positive_rate";
  if(paid.signum()==0)return "zero_tuition";
  return claimed?"already_confirmed":"eligible";
 }
 static List<Long> selection(List<Long> ids,Set<Long> eligible){
  if(ids==null||ids.isEmpty()||ids.stream().anyMatch(id->id==null||id<=0)||new HashSet<>(ids).size()!=ids.size()||!eligible.containsAll(ids))throw IntakeProblem.invalid("semesterIds");
  return ids.stream().sorted().toList();
 }
}
