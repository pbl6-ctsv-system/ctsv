package pbl6.ctsv.hocbong.validation;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
public final class HocBongEtagGuard {
    public static void match(String actual,String supplied) {
        if(supplied==null) throw new HocBongFailure(428,"PRECONDITION_REQUIRED","If-Match");
        if(!supplied.matches("\"[A-Za-z0-9_-]+\"")) throw HocBongFailure.invalid("If-Match");
        if(!actual.equals(supplied)) throw new HocBongFailure(412,"VERSION_CONFLICT","If-Match");
    }
    private HocBongEtagGuard(){}
}
