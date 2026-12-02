package pbl6.ctsv.mghp.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class ApplicationExportService {
 private final ReportsService reports;private final ObjectMapper json;
 ApplicationExportService(ReportsService reports,ObjectMapper json){this.reports=reports;this.json=json;}
 ApplicationExport.Data read(AuthAccess.Principal principal,ApplicationExport.Filter filter){return ApplicationExport.from(reports.snapshot(principal,new ReportsFilter("operations",null,null,null,List.of()),filter.semesterIds()),filter,json);}
 Map<String,Object> options(AuthAccess.Principal principal){
  var s=reports.snapshot(principal,new ReportsFilter("operations",null,null,null,List.of()));var semesters=new LinkedHashMap<String,Object>();
  for(var r:s.rounds()){var row=new LinkedHashMap<String,Object>();row.put("id",r.get("semesterId"));row.put("name",r.get("semesterName"));row.put("academicYear",r.get("academicYear"));semesters.put((String)r.get("semesterId"),row);}
  return Map.of("semesters",semesters.values(),"policies",s.cases().stream().map(ReportsMetrics.Case::policyCode).filter(Objects::nonNull).distinct().sorted().map(c->Map.of("code",c)).toList(),"states",ApplicationExport.STATES.entrySet().stream().map(e->Map.of("code",e.getKey(),"label",e.getValue())).toList());
 }
}
