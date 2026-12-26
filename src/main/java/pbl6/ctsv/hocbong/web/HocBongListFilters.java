package pbl6.ctsv.hocbong.web;

import java.util.Set;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Validation shared only by optional list filters; never changes a business transition. */
public final class HocBongListFilters {
    public static String year(String year){
        if(year==null)return null;
        if(!year.matches("[0-9]{4}-[0-9]{4}"))throw HocBongFailure.invalid("academicYear");
        int first=Integer.parseInt(year.substring(0,4)),last=Integer.parseInt(year.substring(5));
        if(first<1||last!=first+1)throw HocBongFailure.invalid("academicYear");return year;
    }
    public static String search(String query){
        if(query==null)return null;if(query.length()>200)throw HocBongFailure.invalid("q");
        return query.isBlank()?null:query.trim();
    }
    public static String entryType(String type){
        if(type!=null&&!Set.of("grant","adjustment").contains(type))throw HocBongFailure.invalid("entryType");return type;
    }
    private HocBongListFilters(){}
}
