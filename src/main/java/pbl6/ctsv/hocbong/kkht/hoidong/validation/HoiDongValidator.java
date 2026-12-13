package pbl6.ctsv.hocbong.kkht.hoidong.validation;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.*;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class HoiDongValidator {
 public static Lenh command(JsonNode n){
  fields(n,Set.of("resultHash","baseRevisionId","selection","changes","confirmAdjustmentRemoval"),Set.of());
  String hash=text(n,"resultHash");if(!hash.matches("[A-Za-z0-9_-]{43}"))throw bad("resultHash");
  Long parent=n.get("baseRevisionId").isNull()?null:id(n,"baseRevisionId");
  var s=n.get("selection");String mode=text(s,"mode");List<Long> ids=List.of();Long export=null;
  switch(mode){
   case "all","none","previous"->fields(s,Set.of("mode"),Set.of());
   case "export"->{fields(s,Set.of("mode","exportId"),Set.of());export=id(s,"exportId");}
   case "explicit"->{fields(s,Set.of("mode","resultIds"),Set.of());var a=s.get("resultIds");if(!a.isArray())throw bad("resultIds");var set=new HashSet<Long>();var values=new ArrayList<Long>();for(var value:a){if(!value.isTextual())throw bad("resultIds");long v=HocBongRequestValidator.id("resultIds",value.textValue());if(!set.add(v))throw bad("resultIds");values.add(v);}ids=List.copyOf(values);}
   default->throw bad("mode");
  }
  if(mode.equals("previous")&&parent==null)throw bad("baseRevisionId");var a=n.get("changes");if(!a.isArray())throw bad("changes");var changes=new ArrayList<ThayDoi>();var unique=new HashSet<Long>();
  for(var change:a){fields(change,Set.of("resultId"),Set.of("finalAmount","reason"));if(change.size()<2)throw bad("changes");long result=id(change,"resultId");if(!unique.add(result))throw bad("resultId");BigDecimal amount=null;
   if(change.has("finalAmount")){String value=text(change,"finalAmount");if(!value.matches("0|[1-9][0-9]{0,37}"))throw bad("finalAmount");amount=new BigDecimal(value);}
   String reason=null;if(change.has("reason")){reason=text(change,"reason").strip();if(reason.length()>2000||reason.chars().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t'))throw bad("reason");if(reason.isEmpty())reason=null;}
   changes.add(new ThayDoi(result,amount,reason,change.has("reason")));
  }
  if(!n.get("confirmAdjustmentRemoval").isBoolean())throw bad("confirmAdjustmentRemoval");
  return new Lenh(hash,parent,new LuaChon(mode,ids,export),changes,n.get("confirmAdjustmentRemoval").booleanValue());
 }
 public static String decision(String value){if(value!=null&&!Set.of("CAP","KHONG_CAP").contains(value))throw bad("decision");return value;}
 private static long id(JsonNode n,String key){return HocBongRequestValidator.id(key,text(n,key));}
 private static String text(JsonNode n,String key){if(n==null||!n.isObject()||n.get(key)==null||!n.get(key).isTextual())throw bad(key);return n.get(key).textValue();}
 private static void fields(JsonNode n,Set<String> required,Set<String> optional){if(n==null||!n.isObject())throw bad("body");var actual=new HashSet<String>();n.fieldNames().forEachRemaining(actual::add);var all=new HashSet<>(required);all.addAll(optional);if(!actual.containsAll(required)||!all.containsAll(actual))throw bad("body");}
 private static HocBongFailure bad(String field){return HocBongFailure.invalid(field);}
 private HoiDongValidator(){}
}
