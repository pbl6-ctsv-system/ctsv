package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import static pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.*;

public final class NoticeRules {
    public static void only(JsonNode n,String... fields) {
        if(n==null||!n.isObject())throw HocBongFailure.invalid("body");
        var allowed=Set.of(fields);n.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw HocBongFailure.invalid(k);});
    }
    static String text(JsonNode n,String field,int max,boolean empty) {
        if(n==null||!n.isTextual()||n.textValue().length()>max||(!empty&&n.textValue().isBlank()))throw HocBongFailure.invalid(field);
        return n.textValue().trim();
    }
    static long id(JsonNode n,String field){return HocBongRequestValidator.id(field,text(n,field,19,false));}
    private static String money(JsonNode n,String field,boolean zero){
        String v=text(n,field,15,false);
        if(!v.matches("0|[1-9][0-9]{0,14}")||!zero&&v.equals("0"))throw HocBongFailure.invalid(field);
        return v;
    }
    private static OffsetDateTime instant(JsonNode n,String field){
        try{
            var v=OffsetDateTime.parse(text(n,field,35,false)).withOffsetSameInstant(ZoneOffset.UTC);
            if(v.getYear()<2000||v.getYear()>2199||v.getSecond()!=0||v.getNano()!=0)throw new IllegalArgumentException();
            return v;
        }catch(Exception e){throw HocBongFailure.invalid(field);}
    }
    public static SponsorInput sponsor(JsonNode n){
        only(n,"name","contact","active");
        if(!n.path("active").isBoolean())throw HocBongFailure.invalid("active");
        return new SponsorInput(text(n.get("name"),"name",200,false),text(n.get("contact"),"contact",2000,true),n.get("active").booleanValue());
    }
    public static NoticeInput notice(JsonNode n){
        only(n,"title","content","conditions","sponsorId","academicYear","awardAmount","annualThreshold","formId","opensAt","closesAt");
        String year=text(n.get("academicYear"),"academicYear",9,false);
        if(!year.matches("20[0-9]{2}-20[0-9]{2}")||Integer.parseInt(year.substring(5))!=Integer.parseInt(year.substring(0,4))+1)throw HocBongFailure.invalid("academicYear");
        var opens=instant(n.get("opensAt"),"opensAt");var closes=instant(n.get("closesAt"),"closesAt");
        if(!opens.isBefore(closes))throw HocBongFailure.invalid("closesAt");
        return new NoticeInput(text(n.get("title"),"title",200,false),text(n.get("content"),"content",20000,false),
            text(n.get("conditions"),"conditions",10000,false),id(n.get("sponsorId"),"sponsorId"),year,
            money(n.get("awardAmount"),"awardAmount",false),money(n.get("annualThreshold"),"annualThreshold",true),id(n.get("formId"),"formId"),opens,closes);
    }
    public static String status(String v){if(v!=null&&!Set.of("NHAP","DANG_HIEN","DA_AN").contains(v))throw HocBongFailure.invalid("status");return v;}
    public static boolean accepting(String status,OffsetDateTime opens,OffsetDateTime closes,OffsetDateTime now){return "DANG_HIEN".equals(status)&&!now.isBefore(opens)&&now.isBefore(closes);}
    private NoticeRules() {}
}
