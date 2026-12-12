package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.*;
import java.text.Normalizer;
import java.util.*;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;

public final class NhomCtdtValidator {
 public record Tao(String name,long cohortId,long facultyId,long nationalMajorId,List<Long> programmeIds,long semesterId,BigDecimal openingBalance,String catalogRevision) {}
 public record Sua(List<Long> programmeIds,String catalogRevision) {}
 public static Tao tao(JsonNode b){
  shape(b,Set.of("name","cohortId","facultyId","nationalMajorId","programmeIds","semesterId","openingBalance","catalogRevision"));
  String name=Normalizer.normalize(text(b,"name").strip(),Normalizer.Form.NFC);if(name.isEmpty()||name.length()>256||name.chars().anyMatch(c->Character.isISOControl(c)))throw HocBongFailure.invalid("name");
  return new Tao(name,id(b,"cohortId"),id(b,"facultyId"),id(b,"nationalMajorId"),ids(b.get("programmeIds")),id(b,"semesterId"),tien(text(b,"openingBalance")),revision(b));
 }
 public static Sua sua(JsonNode b){shape(b,Set.of("programmeIds","catalogRevision"));return new Sua(ids(b.get("programmeIds")),revision(b));}
 private static void shape(JsonNode b,Set<String> fields){if(b==null||!b.isObject()||b.size()!=fields.size())throw HocBongFailure.invalid("body");for(String field:fields)if(!b.has(field))throw HocBongFailure.invalid(field);}
 private static String revision(JsonNode b){String value=text(b,"catalogRevision");try{if(value.length()!=43||!Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(value)).equals(value))throw HocBongFailure.invalid("catalogRevision");return value;}catch(IllegalArgumentException e){throw HocBongFailure.invalid("catalogRevision");}}
 private static String text(JsonNode b,String field){if(!b.path(field).isTextual())throw HocBongFailure.invalid(field);return b.path(field).textValue();}
 private static long id(JsonNode b,String field){return HocBongRequestValidator.id(field,text(b,field));}
 private static List<Long> ids(JsonNode a){if(a==null||!a.isArray()||a.isEmpty()||a.size()>2000)throw HocBongFailure.invalid("programmeIds");var ids=new TreeSet<Long>();for(var v:a){if(!v.isTextual()||!ids.add(HocBongRequestValidator.id("programmeIds",v.textValue())))throw HocBongFailure.invalid("programmeIds");}return List.copyOf(ids);}
 public static BigDecimal tien(String raw){try{if(raw==null||raw.length()>39||!raw.matches("-?(0|[1-9][0-9]*)(\\.[0-9]{1,12})?"))throw HocBongFailure.invalid("openingBalance");var value=new BigDecimal(raw);if(value.setScale(12,RoundingMode.UNNECESSARY).precision()>37)throw HocBongFailure.invalid("openingBalance");return value.stripTrailingZeros();}catch(ArithmeticException|NumberFormatException e){throw HocBongFailure.invalid("openingBalance");}}
 public static Integer nam(String raw){return raw!=null&&raw.strip().matches("[1-9][0-9]{3}")?Integer.valueOf(raw.strip()):null;}
 public static boolean hopLe(ChuongTrinh p,Integer year){return year!=null&&year.equals(nam(p.year()))&&p.startSemesterId()!=null&&p.startPresent()&&p.startSemesterCode()!=null&&p.startSemesterCode().matches("[0-9]{2}(10|20|21)")&&Integer.parseInt(p.startSemesterCode().substring(0,2))==year%100;}
 public static List<ChuongTrinh> chon(DanhMuc data,long cohort,long faculty,long major,List<Long> ids){
  var c=data.cohorts().stream().filter(v->v.id()==cohort).findFirst().orElseThrow(NhomCtdtValidator::stale);
  var n=data.majors().stream().filter(v->v.id()==major&&v.present()&&Objects.equals(v.facultyId(),faculty)).findFirst().orElseThrow(NhomCtdtValidator::stale);
  if(ids==null||ids.isEmpty()||ids.size()>2000||new HashSet<>(ids).size()!=ids.size())throw stale();
  var result=data.programmes().stream().filter(p->ids.contains(p.id())&&Objects.equals(p.nationalMajorId(),n.id())&&hopLe(p,nam(c.year()))).sorted(Comparator.comparingLong(ChuongTrinh::id)).toList();
  if(result.size()!=ids.size())throw stale();return result;
 }
 private static HocBongFailure stale(){return new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");}
 private NhomCtdtValidator(){}
}
