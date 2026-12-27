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
        var remaining=requestIds(requests);
        var values=new LinkedHashMap<String,Academic>();
        for(var row:source.read(requests)){
            if(!remaining.remove(row.reference()))throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
            values.put(Long.toString(row.reference()),map(row));
        }
        if(!remaining.isEmpty())throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return values;
    }
    public List<StudentAcademicSource.Scores> page(List<StudentAcademicSource.AtDate> candidates,String metric,String direction,int page,int size){
        var allowed=requestIds(candidates);
        var rows=source.pageByScore(candidates,"average".equals(metric)?StudentAcademicSource.Metric.AVERAGE:StudentAcademicSource.Metric.CONDUCT,"asc".equals(direction)?StudentAcademicSource.Direction.ASC:StudentAcademicSource.Direction.DESC,page,size);

        if(rows.size()!=Math.min(size,Math.max(0,candidates.size()-Math.multiplyExact(page,size)))||rows.stream().anyMatch(r->!allowed.remove(r.reference())))throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return rows;
    }
    private static Set<Long> requestIds(List<StudentAcademicSource.AtDate> requests){
        var ids=new HashSet<Long>();
        for(var request:requests){
            if(!ids.add(request.reference()))throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
        }
        return ids;
    }
    public static Academic map(StudentAcademicSource.Scores s){return new Academic(s.referenceDate().toString(),s.semesterId()==null?null:s.semesterId().toString(),s.semesterName(),s.academicYear(),s.average()==null?null:s.average().toPlainString(),s.conduct()==null?null:s.conduct().toPlainString(),s.status());}
}
