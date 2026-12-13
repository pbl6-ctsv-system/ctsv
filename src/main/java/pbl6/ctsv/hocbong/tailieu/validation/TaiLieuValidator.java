package pbl6.ctsv.hocbong.tailieu.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.*;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class TaiLieuValidator {
 public static Tao create(JsonNode node){
  fields(node,Set.of("type","scope","fileId","sha256"));String type=text(node,"type");
  if(!Set.of("BIEN_BAN_HOI_DONG","DANH_SACH_KET_QUA").contains(type))throw HocBongFailure.invalid("type");
  PhamVi scope=scope(node.get("scope"));if(type.equals("BIEN_BAN_HOI_DONG")&&!scope.kind().equals("round"))throw HocBongFailure.invalid("scope");
  return new Tao(type,scope,id(node,"fileId"),hash(node));
 }
 public static Thay replace(JsonNode node){fields(node,Set.of("fileId","sha256"));return new Thay(id(node,"fileId"),hash(node));}
 private static PhamVi scope(JsonNode node){
  if(node==null||!node.isObject())throw HocBongFailure.invalid("scope");String kind=text(node,"kind");
  return switch(kind){
   case "round"->{fields(node,Set.of("kind"));yield new PhamVi(kind,null,null,null);}
   case "group"->{fields(node,Set.of("kind","groupId"));yield new PhamVi(kind,""+id(node,"groupId"),null,null);}
   case "national-major"->{fields(node,Set.of("kind","nationalMajorId"));yield new PhamVi(kind,null,""+id(node,"nationalMajorId"),null);}
   case "programme"->{fields(node,Set.of("kind","groupId","programmeId"));yield new PhamVi(kind,""+id(node,"groupId"),null,""+id(node,"programmeId"));}
   default->throw HocBongFailure.invalid("scope");
  };
 }
 private static String hash(JsonNode node){String v=text(node,"sha256");if(!v.matches("[a-f0-9]{64}"))throw HocBongFailure.invalid("sha256");return v;}
 private static long id(JsonNode node,String name){return HocBongRequestValidator.id(name,text(node,name));}
 private static String text(JsonNode node,String name){var v=node.get(name);if(v==null||!v.isTextual())throw HocBongFailure.invalid(name);return v.textValue();}
 private static void fields(JsonNode n,Set<String> expected){if(n==null||!n.isObject())throw HocBongFailure.invalid("body");Set<String> actual=new HashSet<>();n.fieldNames().forEachRemaining(actual::add);if(!actual.equals(expected))throw HocBongFailure.invalid("body");}
 private TaiLieuValidator(){}
}
