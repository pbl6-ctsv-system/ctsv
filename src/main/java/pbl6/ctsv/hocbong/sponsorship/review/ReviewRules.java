package pbl6.ctsv.hocbong.sponsorship.review;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.Set;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationRules;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
public final class ReviewRules {
 public static final Set<String> STAGES=Set.of("DA_RUT","CAN_BO_SUNG","CHUA_SO_DUYET","CAN_SO_DUYET_LAI","DU_HO_SO","DA_HEN","DA_DOI_CHIEU","CO_KET_QUA_DU_KIEN");
 public static String stage(String value){if(value!=null&&!STAGES.contains(value))throw HocBongFailure.invalid("stage");return value;}
 public record Complete(int submissionNumber,String note){}
 public record Schedule(int submissionNumber,OffsetDateTime scheduledAt,String location){}
 public record Compare(int submissionNumber,boolean matchesOriginal,String note){}
 public record Propose(int submissionNumber,long comparisonId,String outcome,String note){}
 static int number(JsonNode n){var v=n.path("submissionNumber");if(!v.isIntegralNumber()||!v.canConvertToInt()||v.intValue()<1)throw HocBongFailure.invalid("submissionNumber");return v.intValue();}
 static String text(JsonNode n,String f,int max,boolean required){var v=n.path(f);if(v.isMissingNode()||v.isNull()){if(!required)return null;throw HocBongFailure.invalid(f);}if(!v.isTextual()||v.textValue().contains("\0")||v.textValue().length()>max||required&&v.textValue().isBlank())throw HocBongFailure.invalid(f);return v.textValue().trim().isEmpty()?null:v.textValue().trim();}
 public static Complete complete(JsonNode n){ApplicationRules.only(n,"submissionNumber","note");return new Complete(number(n),text(n,"note",2000,false));}
 public static Schedule schedule(JsonNode n){ApplicationRules.only(n,"submissionNumber","scheduledAt","location");String t=text(n,"scheduledAt",40,true);try{var d=OffsetDateTime.parse(t).withOffsetSameInstant(ZoneOffset.UTC);if(d.getYear()<1||d.getYear()>9999)throw HocBongFailure.invalid("scheduledAt");return new Schedule(number(n),d.withNano(d.getNano()/100*100),text(n,"location",500,true));}catch(DateTimeException e){throw HocBongFailure.invalid("scheduledAt");}}
 public static Compare compare(JsonNode n){ApplicationRules.only(n,"submissionNumber","matchesOriginal","note");if(!n.path("matchesOriginal").isBoolean())throw HocBongFailure.invalid("matchesOriginal");boolean match=n.get("matchesOriginal").booleanValue();return new Compare(number(n),match,text(n,"note",2000,!match));}
 public static Propose propose(JsonNode n){ApplicationRules.only(n,"submissionNumber","comparisonId","outcome","note");String o=text(n,"outcome",32,true);if(!Set.of("TRUNG_TUYEN","KHONG_TRUNG_TUYEN","CHO_HOI_DONG").contains(o))throw HocBongFailure.invalid("outcome");long id=pbl6.ctsv.hocbong.validation.HocBongRequestValidator.id("comparisonId",text(n,"comparisonId",19,true));return new Propose(number(n),id,o,text(n,"note",2000,!o.equals("TRUNG_TUYEN")));}
 private ReviewRules(){}
}
