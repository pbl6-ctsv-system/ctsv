package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.Dong;

/** Replays the already stored values, never fetches newer source values to repair an output. */
public final class KiemTraKetQua {
 private final ObjectMapper json;
 public KiemTraKetQua(ObjectMapper json){this.json=json;}
 public XepHangKetQua.Dong kiemTra(Dong r,String policy,boolean graduation,String filter){
  try{
   if(r.format()<2||r.format()>6)throw invalid();var input=dauVao(r);
   var gate=r.format()==6?HocVuXet.danhGia(json,policy,graduation,filter,input,json.treeToValue(json.readTree(r.sourceBasis()).path("academic"),HocVuXet.CanCu.class)):new DieuKienEngine(json).danhGia(policy,graduation,filter,input);var classified=new PhanLoaiEngine(json).danhGia(policy,gate);var amount=TienHocBong.tinh(classified);
   var expected=gate.dieuKien().stream().sorted(Comparator.comparing(DieuKienEngine.KiemTra::ma)).toList();
   if(!Objects.equals(r.gate(),gate.trangThai())||!Objects.equals(r.status(),classified.trangThai())||!Objects.equals(r.reason(),classified.lyDo())||!Objects.equals(r.level(),classified.loai())||!decimal(r.multiplier(),classified.heSo())||!Objects.equals(r.unrounded(),TienHocBong.canonical(amount.chuaLamTron()))||!decimal(r.amount(),amount.tuDong())||!expected.equals(r.conditions())
    ||!json.readTree(r.classification()).equals(json.valueToTree(classified.doiChieu()))||!Objects.equals(r.amountBasis()==null?null:json.readTree(r.amountBasis()),amount.canCu()==null?null:json.valueToTree(amount.canCu())))throw invalid();
   return new XepHangKetQua.Dong(r.id(),r.studentId(),r.cohortId(),r.groupId(),r.status(),r.level(),r.average(),r.conduct(),r.tuition(),r.amount());
  }catch(HocBongFailure e){if(e.code().equals("RESULT_INTEGRITY_FAILED"))throw e;throw invalid();}catch(Exception e){throw invalid();}
 }
 public DieuKienEngine.DauVao dauVao(Dong r){try{
  JsonNode basis=r.format()==6?json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(r.sourceBasis()):json.readTree(r.sourceBasis());var courses=json.convertValue(basis.path("courses"),new com.fasterxml.jackson.core.type.TypeReference<List<DieuKienEngine.HocPhan>>(){});
  var graduation=basis.get("graduationEligible");if(graduation!=null&&!graduation.isNull()&&!graduation.isBoolean())throw invalid();
  var program=basis.get("programType");if(program!=null&&!program.isNull()&&!program.isTextual())throw invalid();
  return new DieuKienEngine.DauVao(r.studentId(),r.programmeId(),r.average(),r.conduct(),graduation==null||graduation.isNull()?null:graduation.booleanValue(),program==null||program.isNull()?null:program.textValue(),r.tuition(),courses,r.tuitionDue(),r.format()>=3,r.format()>=4,r.format()>=5);
 }catch(HocBongFailure e){throw e;}catch(Exception e){throw invalid();}}
 private static boolean decimal(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
 private static HocBongFailure invalid(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}
