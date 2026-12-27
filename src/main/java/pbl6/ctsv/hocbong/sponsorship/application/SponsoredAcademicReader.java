package pbl6.ctsv.hocbong.sponsorship.application;

import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.StudentAcademicSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.application.entity.SponsoredApplication;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationContextDtos.*;

/** Maps Foundation data for display only. Callers authorize the application set first. */
public class SponsoredAcademicReader {
    private final StudentAcademicSource source;
    public SponsoredAcademicReader(StudentAcademicSource source){this.source=source;}
    public static StudentAcademicSource.AtDate request(long id,long student,OffsetDateTime submittedAt){return new StudentAcademicSource.AtDate(id,student,submittedAt.atZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate());}
    public Map<String,Academic> read(List<SponsoredApplication> applications){
        var requests=applications.stream().map(a->request(a.getId(),a.getStudentId(),a.getSubmittedAt())).toList();
        return readRequests(requests);
    }
    public Map<String,Academic> readRequests(List<StudentAcademicSource.AtDate> requests){
        var values=new LinkedHashMap<String,Academic>();
        for(var row:source.read(requests)){String id=Long.toString(row.reference());if(values.put(id,map(row))!=null||requests.stream().noneMatch(q->q.reference()==row.reference()))throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}
        if(values.size()!=requests.size())throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return values;
    }
    public List<StudentAcademicSource.Scores> page(List<StudentAcademicSource.AtDate> candidates,String metric,String direction,int page,int size){
        var rows=source.pageByScore(candidates,"average".equals(metric)?StudentAcademicSource.Metric.AVERAGE:StudentAcademicSource.Metric.CONDUCT,"asc".equals(direction)?StudentAcademicSource.Direction.ASC:StudentAcademicSource.Direction.DESC,page,size);
        var keys=new HashSet<Long>();var allowed=new HashSet<Long>();candidates.forEach(c->allowed.add(c.reference()));
        if(rows.size()!=Math.min(size,Math.max(0,candidates.size()-Math.multiplyExact(page,size)))||rows.stream().anyMatch(r->!allowed.contains(r.reference())||!keys.add(r.reference())))throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return rows;
    }
    public static Academic map(StudentAcademicSource.Scores s){return new Academic(s.referenceDate().toString(),s.semesterId()==null?null:s.semesterId().toString(),s.semesterName(),s.academicYear(),s.average()==null?null:s.average().toPlainString(),s.conduct()==null?null:s.conduct().toPlainString(),s.status());}
}
