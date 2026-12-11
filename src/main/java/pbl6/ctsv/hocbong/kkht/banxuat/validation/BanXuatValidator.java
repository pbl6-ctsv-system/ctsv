package pbl6.ctsv.hocbong.kkht.banxuat.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.XacNhan;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatExcel;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class BanXuatValidator {
 public static XacNhan command(JsonNode body){
  if(body==null||!body.isObject())throw HocBongFailure.invalid("body");
  var names=new HashSet<String>();body.fieldNames().forEachRemaining(names::add);
  if(!names.equals(Set.of("requestId","selectionId","templateVersion")))throw HocBongFailure.invalid("body");
  String template=text(body,"templateVersion");if(!BanXuatExcel.VERSION.equals(template))throw HocBongFailure.invalid("templateVersion");
  return new XacNhan(HocBongRequestValidator.requestId(text(body,"requestId")),HocBongRequestValidator.id("selectionId",text(body,"selectionId")),template);
 }
 private static String text(JsonNode node,String name){var value=node.get(name);if(value==null||!value.isTextual())throw HocBongFailure.invalid(name);return value.textValue();}
 private BanXuatValidator() {}
}
