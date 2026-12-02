package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
/** Pure classification after gates, using the accepted run's policy snapshot. */
public final class PhanLoaiEngine {
 public record DoiChieu(String loai,String diemHocBongToiThieu,int diemRenLuyenToiThieu,boolean dat) {}
 public record KetQua(DieuKienEngine.KetQua dieuKien,String trangThai,String lyDo,String loai,BigDecimal heSo,List<DoiChieu> doiChieu){public KetQua{doiChieu=List.copyOf(doiChieu);}}
 private final ObjectMapper json;
 public PhanLoaiEngine(ObjectMapper json){this.json=json;}
 public KetQua danhGia(String policy,DieuKienEngine.KetQua gate){
  if(!Set.of("DAT","KHONG_DAT","KHONG_XET").contains(gate.trangThai()))throw unsupported();
  if(!gate.trangThai().equals("DAT"))return new KetQua(gate,gate.trangThai(),gate.lyDo(),null,null,List.of());
  var average=gate.dauVao().diemTrungBinh();var conduct=gate.dauVao().diemRenLuyen();
  if(average==null||conduct==null||average.signum()<0||average.compareTo(BigDecimal.TEN)>0||conduct.signum()<0||conduct.compareTo(new BigDecimal("100"))>0)throw new HocBongFailure(409,"PREPARED_DATA_NOT_READY");
  var levels=doc(policy);var checks=new ArrayList<DoiChieu>();
  for(var level:levels){boolean passes=average.compareTo(level.average())>=0&&conduct.compareTo(BigDecimal.valueOf(level.conduct()))>=0;
   checks.add(new DoiChieu(level.name(),level.average().stripTrailingZeros().toPlainString(),level.conduct(),passes));
   if(passes)return new KetQua(gate,"DAT",null,level.name(),level.multiplier(),checks);
  }
  return new KetQua(gate,"KHONG_DAT","Không đạt ngưỡng phân loại học bổng",null,null,checks);
 }
 private record Muc(String name,BigDecimal average,int conduct,BigDecimal multiplier) {}
 private List<Muc> doc(String policy){
  try{
   var values=json.readTree(policy).path("levels");if(!values.isObject()||values.size()!=3)throw unsupported();var result=new ArrayList<Muc>();
   for(String name:List.of("A","B","C")){var n=values.path(name);if(!n.isObject()||n.size()!=3)throw unsupported();
    var average=decimal(n.path("academicAverageMin"),2,BigDecimal.TEN,false);var factor=decimal(n.path("tuitionMultiplier"),4,new BigDecimal("999999999999999.9999"),true);
    var c=n.path("conductScoreMin");if(!c.isIntegralNumber()||!c.canConvertToInt()||c.intValue()<0||c.intValue()>100)throw unsupported();
    result.add(new Muc(name,average,c.intValue(),factor));
   }
   for(int i=0;i<2;i++){var a=result.get(i);var b=result.get(i+1);if(a.average().compareTo(b.average())<=0||a.conduct()<=b.conduct()||a.multiplier().compareTo(b.multiplier())<0)throw unsupported();}
   return List.copyOf(result);
  }catch(HocBongFailure e){throw e;}catch(Exception e){throw unsupported();}
 }
 private static BigDecimal decimal(com.fasterxml.jackson.databind.JsonNode n,int scale,BigDecimal max,boolean positive){
  if(!n.isTextual()||!n.textValue().matches("[0-9]+(\\.[0-9]+)?"))throw unsupported();var v=new BigDecimal(n.textValue());
  if(v.scale()>scale||v.signum()<0||positive&&v.signum()==0||v.compareTo(max)>0)throw unsupported();return v;
 }
 private static HocBongFailure unsupported(){return new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}
}
