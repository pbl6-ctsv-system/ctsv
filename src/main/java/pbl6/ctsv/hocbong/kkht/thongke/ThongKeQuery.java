package pbl6.ctsv.hocbong.kkht.thongke;

import java.util.Map;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import static pbl6.ctsv.hocbong.web.HocBongHttp.parameter;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

public final class ThongKeQuery {
    public static Filters parse(Map<String,String[]> q) {
        String year=year(parameter(q,"academicYear"));
        if(year==null)throw HocBongFailure.invalid("academicYear");
        return new Filters(year,id(q,"semesterId"),id(q,"roundId"),id(q,"cohortId"),id(q,"facultyId"),id(q,"groupId"),id(q,"programmeId"));
    }
    public static String year(String year) {
        if(year!=null&&(!year.matches("20[0-9]{2}-[0-9]{4}")||Integer.parseInt(year.substring(5))!=Integer.parseInt(year.substring(0,4))+1))throw HocBongFailure.invalid("academicYear");return year;
    }
    private static String id(Map<String,String[]> q,String key) {
        String s=parameter(q,key);if(s!=null)HocBongRequestValidator.id(key,s);return s;
    }
    public static boolean group(Group g,Filters q) {
        return (q.cohortId()==null||q.cohortId().equals(g.cohortId()))&&(q.facultyId()==null||q.facultyId().equals(g.facultyId()))
            &&(q.groupId()==null||q.groupId().equals(g.id()))&&(q.programmeId()==null||g.programmes().stream().anyMatch(p->p.id().equals(q.programmeId())));
    }
    public static boolean round(Round r,Filters q) {
        return r.semester().academicYear().equals(q.academicYear())&&(q.semesterId()==null||q.semesterId().equals(r.semester().id()))&&(q.roundId()==null||q.roundId().equals(r.id()));
    }
    private ThongKeQuery() {}
}
