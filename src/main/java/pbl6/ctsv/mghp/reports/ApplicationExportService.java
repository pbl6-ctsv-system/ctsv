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
 ApplicationExport.Data read(AuthAccess.Principal principal,ApplicationExport.Filter filter){return ApplicationExport.from(reports.exportSnapshot(principal,filter.semesterIds()),filter,json);}
 Map<String,Object> options(AuthAccess.Principal principal){
  var s=reports.exportSnapshot(principal,List.of());
  var rounds=s.rounds().stream().map(r->{var row=new LinkedHashMap<String,Object>();for(String k:List.of("id","code","name","semesterId","semesterName","academicYear"))row.put(k,r.get(k));return row;}).toList();
  var semesters=new LinkedHashMap<String,Object>();for(var r:s.rounds()){var row=new LinkedHashMap<String,Object>();for(String k:List.of("academicYear"))row.put(k,r.get(k));row.put("id",r.get("semesterId"));row.put("name",r.get("semesterName"));semesters.put((String)r.get("semesterId"),row);}
  return Map.of("rounds",rounds,"semesters",semesters.values(),"policies",s.cases().stream().map(ReportsMetrics.Case::policyCode).filter(Objects::nonNull).distinct().sorted().map(c->Map.of("code",c)).toList(),"states",ApplicationExport.STATES.entrySet().stream().map(e->Map.of("code",e.getKey(),"label",e.getValue())).toList());
 }
}
