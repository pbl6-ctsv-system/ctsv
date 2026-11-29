package pbl6.ctsv.mghp.reports;

import java.math.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Pure, shared count/denominator rules for cards, charts and drill-down. */
final class ReportsMetrics {
 record Case(String applicationId,String applicationCode,String studentId,String studentCode,String fullName,String classCode,
             String roundId,String roundName,String semesterId,String semesterName,String academicYear,String policyCode,
             String facultyId,String facultyName,String stage,String paperResult,boolean hadSupplement) {
  Case(String applicationId,String applicationCode,String studentId,String studentCode,String fullName,String classCode,String roundId,String roundName,String semesterId,String semesterName,String academicYear,String policyCode,String facultyId,String facultyName,String stage){this(applicationId,applicationCode,studentId,studentCode,fullName,classCode,roundId,roundName,semesterId,semesterName,academicYear,policyCode,facultyId,facultyName,stage,null,false);}
 }
 record Totals(long applicationCount,long studentCount,long pendingApplicationCount,long grantedStudentCount,long notGrantedStudentCount,
               long pendingStudentCount,BigDecimal grantRate,long completedRoundCount) {}
 record Group(String key,String label,long applicationCount,long studentCount,long grantedStudentCount) {}
 record Operations(long supplementedApplicationCount,BigDecimal supplementRate,long paperEvaluatedApplicationCount,long paperRejectedApplicationCount,BigDecimal paperRejectionRate){}
 static BigDecimal ratio(long numerator,long denominator){return denominator==0?null:BigDecimal.valueOf(numerator*100).divide(BigDecimal.valueOf(denominator),1,RoundingMode.HALF_UP);}
 static Operations operations(List<Case> data){long total=data.stream().map(Case::applicationId).distinct().count(),supplemented=data.stream().filter(Case::hadSupplement).map(Case::applicationId).distinct().count(),paper=data.stream().filter(c->"approved".equals(c.paperResult())||"rejected".equals(c.paperResult())).map(Case::applicationId).distinct().count(),rejected=data.stream().filter(c->"rejected".equals(c.paperResult())).map(Case::applicationId).distinct().count();return new Operations(supplemented,ratio(supplemented,total),paper,rejected,ratio(rejected,paper));}
 static final Map<String,String> STAGES;
 static {var labels=new LinkedHashMap<String,String>();
  labels.put("online_pending","Chờ xử lý hồ sơ online");labels.put("supplementing","Chờ sinh viên bổ sung");labels.put("supplement_responded","Sinh viên đã bổ sung");
  labels.put("hard_copy_pending","Chờ đối chiếu bản cứng");labels.put("council_pending","Chờ Hội đồng / công bố");labels.put("selected","Được chọn");
  labels.put("not_selected","Không được chọn");labels.put("rejected","Từ chối");labels.put("withdrawn","Đã rút");labels.put("unspecified","Chưa đủ dữ liệu trạng thái");STAGES=Collections.unmodifiableMap(labels);
 }
 static boolean pending(Case c){return !Set.of("selected","not_selected","rejected","withdrawn").contains(c.stage());}
 static Map<String,String> outcomes(List<Case> data){
  var scores=new HashMap<String,Integer>();for(var c:data)scores.merge(c.studentId(),"selected".equals(c.stage())?3:pending(c)?2:1,Math::max);
  var out=new HashMap<String,String>();scores.forEach((k,v)->out.put(k,v==3?"granted":v==2?"pending":"not_granted"));return out;
 }
 static String outcome(Case c,List<Case> data){return outcomes(data).get(c.studentId());}
 static Totals totals(List<Case> data,long rounds){
  var outcomes=outcomes(data);long students=outcomes.size(),granted=outcomes.values().stream().filter("granted"::equals).count(),pending=outcomes.values().stream().filter("pending"::equals).count();
  return new Totals(data.stream().map(Case::applicationId).distinct().count(),students,data.stream().filter(ReportsMetrics::pending).map(Case::applicationId).distinct().count(),granted,students-granted-pending,pending,
   students==0?null:BigDecimal.valueOf(granted*100).divide(BigDecimal.valueOf(students),1,RoundingMode.HALF_UP),rounds);
 }
 static List<Group> breakdown(List<Case> data,Function<Case,String> key,Function<Case,String> label){
  var groups=data.stream().collect(Collectors.groupingBy(c->Objects.requireNonNullElse(key.apply(c),"UNMAPPED"),TreeMap::new,Collectors.toList()));
  return groups.entrySet().stream().map(e->{var t=totals(e.getValue(),0);return new Group(e.getKey(),Objects.requireNonNullElse(label.apply(e.getValue().getFirst()),"Chưa xác định"),t.applicationCount(),t.studentCount(),t.grantedStudentCount());}).toList();
 }
 static String outcomeLabel(String value){return switch(value){case "granted"->"Được hưởng";case "not_granted"->"Không được hưởng";default->"Chưa có kết quả cuối";};}
}
