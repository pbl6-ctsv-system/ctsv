package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Pure condition phase. Never classifies, allocates money, publishes or creates completion proof. */
public final class DieuKienEngine {
    public record HocPhan(long id,BigDecimal diem,String hocLaiNguon) {}
    public record DauVao(long sinhVienId,long chuongTrinhId,BigDecimal diemTrungBinh,BigDecimal diemRenLuyen,
                         Boolean duDieuKienTotNghiep,String loaiChuongTrinh,BigDecimal hocPhi,List<HocPhan> hocPhan,
                         BigDecimal hocPhiPhaiNop,boolean tachHocPhi,boolean thucNopCoDau,boolean hocPhiTuyChon) {
        public DauVao(long student,long programme,BigDecimal average,BigDecimal conduct,Boolean graduation,String type,BigDecimal paid,List<HocPhan> courses,BigDecimal due,boolean split,boolean signedPaid){
            this(student,programme,average,conduct,graduation,type,paid,courses,due,split,signedPaid,false);
        }
        public DauVao(long student,long programme,BigDecimal average,BigDecimal conduct,Boolean graduation,String type,BigDecimal paid,List<HocPhan> courses,BigDecimal due,boolean split){
            this(student,programme,average,conduct,graduation,type,paid,courses,due,split,false);
        }
        public DauVao(long student,long programme,BigDecimal average,BigDecimal conduct,Boolean graduation,String type,BigDecimal paid,List<HocPhan> courses){
            this(student,programme,average,conduct,graduation,type,paid,courses,null,false);
        }
        public DauVao {hocPhan=List.copyOf(hocPhan);}
    }
    public record KiemTra(String ma,String thucTe,String nguong,String ketQua) {}
    public record KetQua(DauVao dauVao,String trangThai,String lyDo,List<KiemTra> dieuKien) {
        public KetQua {dieuKien=List.copyOf(dieuKien);}
    }
    private static final Set<String> TYPES=Set.of("ACADEMIC_AVERAGE_MIN","CONDUCT_SCORE_MIN","COURSE_FINAL_GRADE_MIN","GRADUATION_ELIGIBLE","PROGRAM_TYPE");
    private final ObjectMapper json;
    public DieuKienEngine(ObjectMapper json){this.json=json;}
    public KetQua danhGiaCoCanhBao(String policy,boolean graduation,String filter,DauVao input){
        return danhGia(policy,graduation,filter,input,true);
    }
    public KetQua danhGia(String policy,boolean graduation,String filter,DauVao input){
        return danhGia(policy,graduation,filter,input,false);
    }
    private KetQua danhGia(String policy,boolean graduation,String filter,DauVao input,boolean optionalCourses){
        if(!Set.of("CN","KS","KHONG_LOC").contains(filter))throw invalid();
        final com.fasterxml.jackson.databind.JsonNode conditions;
        try{conditions=json.readTree(policy).path("conditions");}catch(Exception e){throw unsupported();}
        if(!conditions.isArray())throw unsupported();
        var seen=new HashSet<String>();
        for(var c:conditions){String type=c.path("type").asText();if(!TYPES.contains(type)||!seen.add(type))throw unsupported();}
        if(graduation&&!seen.contains("GRADUATION_ELIGIBLE")||!filter.equals("KHONG_LOC")&&!seen.contains("PROGRAM_TYPE"))throw unsupported();
        if(input.sinhVienId()<1||input.chuongTrinhId()<1||input.hocPhi()==null
                ||input.hocPhi().signum()<0&&!(input.tachHocPhi()&&input.thucNopCoDau()))throw invalid();
        if(input.diemTrungBinh()==null)return new KetQua(input,"KHONG_XET","Không xét: chưa có điểm trung bình học bổng",List.of());
        range(input.diemTrungBinh(),10);var checks=new ArrayList<KiemTra>();
        for(var c:conditions){
            String type=c.path("type").asText(),actual=null,threshold=null;boolean applies=true,passed;
            switch(type){
                case "ACADEMIC_AVERAGE_MIN" -> {threshold=minimum(c,10);actual=number(input.diemTrungBinh());passed=input.diemTrungBinh().compareTo(new BigDecimal(threshold))>=0;}
                case "CONDUCT_SCORE_MIN" -> {range(input.diemRenLuyen(),100);threshold=minimum(c,100);actual=number(input.diemRenLuyen());passed=input.diemRenLuyen().compareTo(new BigDecimal(threshold))>=0;}
                case "COURSE_FINAL_GRADE_MIN" -> {
                    threshold=minimum(c,10);if(input.hocPhan().isEmpty()&&!optionalCourses)throw invalid();var ids=new HashSet<Long>();
                    for(var p:input.hocPhan()){if(p.diem()!=null||!optionalCourses)range(p.diem(),10);if(p.id()<1||!ids.add(p.id()))throw invalid();}
                    var min=input.hocPhan().stream().map(HocPhan::diem).filter(Objects::nonNull).min(BigDecimal::compareTo).orElse(null);
                    actual=min==null?null:number(min);passed=min==null||min.compareTo(new BigDecimal(threshold))>=0;
                    if(optionalCourses&&passed&&(input.hocPhan().isEmpty()||input.hocPhan().stream().anyMatch(p->p.diem()==null))){checks.add(new KiemTra(type,actual,threshold,"CANH_BAO"));continue;}
                }
                case "GRADUATION_ELIGIBLE" -> {applies=graduation;if(applies&&input.duDieuKienTotNghiep()==null)throw invalid();actual=applies?input.duDieuKienTotNghiep().toString():null;threshold=applies?"true":null;passed=!applies||input.duDieuKienTotNghiep();}
                case "PROGRAM_TYPE" -> {applies=!filter.equals("KHONG_LOC");if(applies&&!Set.of("CN","KS").contains(Objects.toString(input.loaiChuongTrinh(),"")))throw invalid();actual=applies?input.loaiChuongTrinh():null;threshold=applies?filter:null;passed=!applies||filter.equals(actual);}
                default -> throw unsupported();
            }
            checks.add(new KiemTra(type,actual,threshold,!applies?"KHONG_AP_DUNG":passed?"DAT":"KHONG_DAT"));
        }
        boolean passed=checks.stream().noneMatch(c->c.ketQua().equals("KHONG_DAT"));
        return new KetQua(input,passed?"DAT":"KHONG_DAT",null,checks);
    }
    private static String minimum(com.fasterxml.jackson.databind.JsonNode c,int max){
        try{var n=c.get("minimum");if(n==null||!n.isTextual()&&!n.isNumber())throw unsupported();var value=new BigDecimal(n.asText());if(value.signum()<0||value.compareTo(BigDecimal.valueOf(max))>0)throw unsupported();return number(value);}
        catch(NumberFormatException e){throw unsupported();}
    }
    private static void range(BigDecimal n,int max){if(n==null||n.signum()<0||n.compareTo(BigDecimal.valueOf(max))>0)throw invalid();}
    private static String number(BigDecimal n){return n.stripTrailingZeros().toPlainString();}
    private static HocBongFailure invalid(){return new HocBongFailure(409,"PREPARED_DATA_NOT_READY");}
    private static HocBongFailure unsupported(){return new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}
}
