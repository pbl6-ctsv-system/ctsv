package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.Set;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.web.HocBongListFilters;

/** Optional, additive read filters. Signing commands and their concurrency protocol do not change. */
public record SigningListQuery(int page,int size,String academicYear,String state) {
    private static final Set<String> STATES=Set.of("unprepared","waiting","queued","upload_intent","uploaded","sign_intent","receipt","unknown","completed","stopped");
    public SigningListQuery {
        if(page<0||size<1||size>100||(long)page*size>100000)throw HocBongFailure.invalid("page");
        academicYear=HocBongListFilters.year(academicYear);
        if(state!=null&&!STATES.contains(state))throw HocBongFailure.invalid("state");
    }
    public static SigningListQuery all(int[] page){return new SigningListQuery(page[0],page[1],null,null);}
    public int[] paging(){return new int[]{page,size};}
    public boolean filtered(){return academicYear!=null||state!=null;}
}
