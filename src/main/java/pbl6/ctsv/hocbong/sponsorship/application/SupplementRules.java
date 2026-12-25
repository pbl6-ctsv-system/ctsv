package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

public final class SupplementRules {
    public record Request(String content,OffsetDateTime deadline) {}
    public static Request request(JsonNode n){
        ApplicationRules.only(n,"content","deadline");
        if(!n.path("content").isTextual()||n.path("content").textValue().isBlank()||n.path("content").textValue().length()>2000||n.path("content").textValue().contains("\0"))throw HocBongFailure.invalid("content");
        if(!n.path("deadline").isTextual()||n.path("deadline").textValue().length()>40)throw HocBongFailure.invalid("deadline");
        try{var deadline=OffsetDateTime.parse(n.get("deadline").textValue()).withOffsetSameInstant(java.time.ZoneOffset.UTC);
            if(deadline.getYear()<1||deadline.getYear()>9999)throw HocBongFailure.invalid("deadline");
            return new Request(n.get("content").textValue().trim(),deadline.withNano(deadline.getNano()/100*100));}
        catch(java.time.DateTimeException e){throw HocBongFailure.invalid("deadline");}
    }
    private SupplementRules() {}
}
