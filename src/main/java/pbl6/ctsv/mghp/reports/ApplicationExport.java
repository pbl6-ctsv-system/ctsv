package pbl6.ctsv.mghp.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.mghp.configuration.PolicyDisplayCodes;

/** Read projection; these labels are not additions to the root status enum. */
final class ApplicationExport {
 private ApplicationExport(){}
 static final Map<String,String> STATES;
 static {var labels=new LinkedHashMap<String,String>();
  String[][] values={{"submitted","Đã nộp"},{"processing","Đang xử lý online"},{"supplementing","Cần bổ sung"},{"supplement_responded","Sinh viên đã bổ sung"},{"approved_v1","Đã duyệt V1"},{"in_progress_v2","Đang đối chiếu bản cứng"},{"approved_v2","Đã duyệt V2"},{"awaiting_council","Chờ Hội đồng"},{"selected","Được chọn"},{"not_selected","Không được chọn"},{"deferred","Chờ xét đợt sau"},{"rejected","Từ chối"},{"withdrawn","Đã rút"},{"unspecified","Chưa đủ dữ liệu trạng thái"}};
  for(var v:values)labels.put(v[0],v[1]);STATES=Collections.unmodifiableMap(labels);
 }
 record Filter(List<Long> semesterIds,List<String> policyCodes,List<String> states,List<Long> roundIds){
  static Filter parse(String semesters,String policies,String states){return parse(semesters,policies,states,null);}
  static Filter parse(String semesters,String policies,String states,String rounds){
   var ids=csv(semesters,"semesterIds").stream().map(v->ReportsController.id(v,"semesterIds")).sorted().toList();
   var codes=csv(policies,"policyCodes");if(codes.stream().anyMatch(v->!PolicyDisplayCodes.valid(v)))throw ReportsProblem.invalid("policyCodes");
   var stages=csv(states,"states");if(!STATES.keySet().containsAll(stages))throw ReportsProblem.invalid("states");
   var roundIds=csv(rounds,"roundIds").stream().map(v->ReportsController.id(v,"roundIds")).sorted().toList();
   return new Filter(ids,codes.stream().sorted().toList(),stages.stream().sorted().toList(),roundIds);
  }
  private static List<String> csv(String value,String field){if(value==null)return List.of();if(value.length()>8000)throw ReportsProblem.invalid(field);var list=List.of(value.split(",",-1));if(list.size()>200||list.stream().anyMatch(String::isBlank)||new HashSet<>(list).size()!=list.size())throw ReportsProblem.invalid(field);return list;}
 }
 record Row(String applicationId,String applicationCode,String studentId,String studentCode,String fullName,String classCode,String semesterId,String semesterName,String academicYear,String roundId,String roundName,String policyCode,String rate,String state,String stateLabel,boolean published){}
 record Data(String asOf,String dataHash,Filter filters,List<Row> rows){
  void requireHash(String expected){if(expected==null||!expected.matches("[0-9a-f]{64}"))throw ReportsProblem.invalid("expectedDataHash");if(!dataHash.equals(expected))throw new ReportsProblem(409,"REPORT_DATA_CHANGED","expectedDataHash");}
  Map<String,Object> json(int page,int size){long start=(long)page*size;var items=start>=rows.size()?List.of():rows.subList((int)start,(int)Math.min(rows.size(),start+size));var out=new LinkedHashMap<String,Object>();out.put("asOf",asOf);out.put("dataHash",dataHash);out.put("filters",filters);out.put("totalElements",rows.size());out.put("studentCount",rows.stream().map(Row::studentId).distinct().count());out.put("roundCount",rows.stream().map(Row::roundId).distinct().count());out.put("page",page);out.put("size",size);out.put("hasMore",start+items.size()<rows.size());out.put("items",items);out.put("previewItems",rows.subList(0,Math.min(4,rows.size())));return out;}
 }
 static Data from(ReportsService.Snapshot snapshot,Filter filter,ObjectMapper json){
  var rows=snapshot.cases().stream().filter(c->filter.semesterIds().isEmpty()||filter.semesterIds().contains(Long.valueOf(c.semesterId())))
   .filter(c->filter.roundIds().isEmpty()||filter.roundIds().contains(Long.valueOf(c.roundId())))
   .filter(c->filter.policyCodes().isEmpty()||filter.policyCodes().contains(c.policyCode()))
   .filter(c->filter.states().isEmpty()||filter.states().contains(c.exportState()))
   .sorted(Comparator.comparing((ReportsMetrics.Case c)->Objects.toString(c.studentCode(),""))
    .thenComparing(c->Long.valueOf(c.semesterId()),Comparator.reverseOrder()).thenComparing(c->Long.valueOf(c.roundId())).thenComparing(c->Long.valueOf(c.applicationId())))
   .map(c->new Row(c.applicationId(),c.applicationCode(),c.studentId(),c.studentCode(),c.fullName(),c.classCode(),c.semesterId(),c.semesterName(),c.academicYear(),c.roundId(),c.roundName(),c.policyCode(),c.policyRate()==null?null:c.policyRate().toPlainString(),c.exportState(),STATES.getOrDefault(c.exportState(),STATES.get("unspecified")),c.published())).toList();
  try{String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(filter,rows))));return new Data(snapshot.asOf(),hash,filter,rows);}catch(Exception e){throw new IllegalStateException("Cannot serialize application report",e);}
 }
 static String state(Map<String,Object> fields,Map<String,Object> facts){
  var choice=Objects.toString(fields.get("councilResult"),"");if(Set.of("selected","not_selected","deferred").contains(choice))return choice;
  String online=Objects.toString(fields.get("onlineStatus"),""),paper=Objects.toString(fields.get("hardCopyStatus"),"");
  if(online.equals("rejected")||paper.equals("rejected"))return "rejected";
  if(online.equals("withdrawn"))return "withdrawn";
  if(Set.of("supplementing","supplement_responded").contains(online))return online;
  if(paper.equals("approved"))return facts.get("closedAt")==null?"approved_v2":"awaiting_council";
  if(paper.equals("in_progress"))return "in_progress_v2";
  if(online.equals("approved"))return "approved_v1";
  String status=Objects.toString(fields.get("status"),"");
  if(status.equals("submitted"))return "submitted";
  return status.equals("processing")?"processing":"unspecified";
 }
}
