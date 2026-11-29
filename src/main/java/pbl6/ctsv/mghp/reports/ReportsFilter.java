package pbl6.ctsv.mghp.reports;
import java.util.*;
import pbl6.ctsv.mghp.configuration.RoundSearch;
record ReportsFilter(String view,String academicYear,Long semesterId,Long roundId,List<Long> compareRoundIds){
 ReportsFilter {
  if(!Set.of("operations","results").contains(view))throw ReportsProblem.invalid("view");
  try{RoundSearch.year(academicYear);}catch(IllegalArgumentException ex){throw ReportsProblem.invalid("academicYear");}
  compareRoundIds=List.copyOf(compareRoundIds);
  if(!compareRoundIds.isEmpty()&&(compareRoundIds.size()<2||compareRoundIds.size()>5||new HashSet<>(compareRoundIds).size()!=compareRoundIds.size()||roundId!=null||!view.equals("operations")))throw ReportsProblem.invalid("compareRoundIds");
 }
 String sql(List<Object> args){String s=new RoundSearch(academicYear,semesterId,roundId).sql("d",args);
  if(!compareRoundIds.isEmpty()){s+=" AND d.id IN("+String.join(",",Collections.nCopies(compareRoundIds.size(),"?"))+")";args.addAll(compareRoundIds);}return s;
 }
}
