package pbl6.ctsv.hocbong.validation;

import pbl6.ctsv.hocbong.exception.HocBongFailure;


/** T00 v0.2.1: source codes determine scholarship periods; raw source order is never used. */
public final class HocBongRequestValidator {

    public static long id(String field,String value) {
        try {
            if(value==null || !value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch(NumberFormatException e) { throw HocBongFailure.invalid(field); }
    }
    public static int[] roundPage(String page,String size) {
        return page(page,size==null?"10":size);
    }
    public static int[] sponsoredPage(String page,String size) {
        var result=page(page,size);
        if(result[1]>50) throw HocBongFailure.invalid("size");
        return result;
    }
    public static int[] page(String page,String size) {
        int p=page==null?0:queryInteger("page",page,true);
        int s=size==null?20:queryInteger("size",size,false);
        if(s>100) throw HocBongFailure.invalid("size");
        if((long)p*s>100000) throw HocBongFailure.invalid("page");
        return new int[]{p,s};
    }
    private static int queryInteger(String field,String value,boolean zeroAllowed) {
        try {
            if(!value.matches(zeroAllowed?"0|[1-9][0-9]*":"[1-9][0-9]*")) throw new NumberFormatException();
            return Integer.parseInt(value);
        } catch(NumberFormatException e) { throw HocBongFailure.invalid(field); }
    }
    public static String queryText(String value) {
        if(value==null) return null;
        String q=value.strip();
        if(q.codePointCount(0,q.length())>128) throw HocBongFailure.invalid("q");
        return q.isEmpty()?null:q;
    }

    public static java.util.UUID requestId(String key) {
        if(key==null || !key.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw HocBongFailure.invalid("Idempotency-Key");
        return java.util.UUID.fromString(key);
    }
}
