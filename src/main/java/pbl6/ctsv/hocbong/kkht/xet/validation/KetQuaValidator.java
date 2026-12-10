package pbl6.ctsv.hocbong.kkht.xet.validation;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.text.Normalizer;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.LuaChon;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
public final class KetQuaValidator {
 public static LuaChon luaChon(JsonNode n,boolean save){
  fields(n,save?Set.of("requestId","resultHash","selection"):Set.of("resultHash","selection"));String revision=text(n,"resultHash");
  try{if(revision.length()!=43||!Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(revision)).equals(revision))throw HocBongFailure.invalid("resultHash");}catch(IllegalArgumentException e){throw HocBongFailure.invalid("resultHash");}
  var selection=n.path("selection");String mode=text(selection,"mode");fields(selection,mode.equals("all")?Set.of("mode"):Set.of("mode","resultIds"));var ids=new ArrayList<Long>();
  if(mode.equals("explicit")){var values=selection.path("resultIds");if(!values.isArray())throw HocBongFailure.invalid("resultIds");for(var v:values){if(!v.isTextual())throw HocBongFailure.invalid("resultIds");ids.add(HocBongRequestValidator.id("resultIds",v.textValue()));}}
  return new LuaChon(revision,mode,ids);
 }
 public static String text(JsonNode n,String field){var v=n.get(field);if(v==null||!v.isTextual())throw HocBongFailure.invalid(field);return v.textValue();}
 private static void fields(JsonNode n,Set<String> allowed){if(!n.isObject())throw HocBongFailure.invalid("request");n.fieldNames().forEachRemaining(f->{if(!allowed.contains(f))throw HocBongFailure.invalid(f);});}
 public static int[] page(String page,String size){try{String p=page==null?"0":page,s=size==null?"20":size;if(!p.matches("0|[1-9][0-9]*")||!s.matches("[1-9][0-9]*"))throw HocBongFailure.invalid("page");int a=Integer.parseInt(p),b=Integer.parseInt(s);if(b>200)throw HocBongFailure.invalid("size");if((long)a*b>100000)throw HocBongFailure.invalid("page");return new int[]{a,b};}catch(NumberFormatException e){throw HocBongFailure.invalid("page");}}
 /** A literal name search, not a SQL pattern or a current student lookup. */
 public static String tenTimKiem(String raw){
  if(raw==null)return null;if(raw.length()>100||raw.codePoints().anyMatch(Character::isISOControl))throw HocBongFailure.invalid("q");
  String value=Normalizer.normalize(raw.strip(),Normalizer.Form.NFC);return value.isEmpty()?null:value;
 }
 public static String chuanHoaTen(String value){return value==null?"":Normalizer.normalize(value,Normalizer.Form.NFD).replaceAll("\\p{M}+","").replace('Đ','D').replace('đ','d').toLowerCase(Locale.ROOT).strip().replaceAll("\\s+"," ");}
 private KetQuaValidator() {}
}
