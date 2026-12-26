package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationRules;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class CouncilRules {
    public record Decision(String applicationId,String decision,String reason) {}
    public static List<Decision> decisions(JsonNode body) {
        ApplicationRules.only(body,"rows");var rows=body.path("rows");
        if(!rows.isArray()||rows.isEmpty()||rows.size()>10000)throw HocBongFailure.invalid("rows");
        var out=new ArrayList<Decision>();var ids=new HashSet<String>();
        for(var row:rows){ApplicationRules.only(row,"applicationId","decision","reason");
            String id=text(row,"applicationId",19,true);HocBongRequestValidator.id("applicationId",id);
            String decision=text(row,"decision",16,true);if(!Set.of("CAP","KHONG_CAP").contains(decision)||!ids.add(id))throw HocBongFailure.invalid("rows");
            out.add(new Decision(id,decision,text(row,"reason",2000,false)));
        }return List.copyOf(out);
    }
    private static String text(JsonNode n,String field,int max,boolean required){var v=n.path(field);if(v.isMissingNode()||v.isNull()){if(!required)return null;throw HocBongFailure.invalid(field);}if(!v.isTextual()||v.asText().length()>max||v.asText().contains("\0")||required&&v.asText().isBlank())throw HocBongFailure.invalid(field);return v.asText().isBlank()?null:v.asText().trim();}
    public static String amount(String decision,String frozenAmount){try{var value=new BigDecimal(frozenAmount);if(!frozenAmount.matches("[0-9]{1,19}")||value.signum()<0)throw new IllegalArgumentException();return decision.equals("CAP")?value.toPlainString():"0";}catch(RuntimeException e){throw new HocBongFailure(409,"COUNCIL_SOURCE_INVALID");}}
    public static void reason(Decision d,String provisional,boolean waiting){boolean changed=!d.decision().equals(provisional.equals("TRUNG_TUYEN")?"CAP":"KHONG_CAP");if((changed||waiting||provisional.equals("CHO_HOI_DONG"))&&(d.reason()==null||d.reason().isBlank()))throw HocBongFailure.invalid("reason");}
    private CouncilRules(){}
}
