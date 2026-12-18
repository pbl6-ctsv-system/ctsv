package pbl6.ctsv.hocbong.kkht.hocvu.validation;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.ToLongFunction;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;

/** Validation only; fund basis includes tuition of every period member. */
public final class DuLieuTheoKyValidator {
    public record Loi(Long sinhVienId,String truong,String ma){}
    public record KetQua(List<Loi> loi,List<Long> khongXet,BigDecimal tongHocPhi){
        public KetQua{loi=List.copyOf(loi);khongXet=List.copyOf(khongXet);}
        public boolean hopLe(){return loi.isEmpty();}
    }
    public KetQua kiemTra(HocVuHocBongTheoKySource.DuLieu data,boolean graduation,boolean requiredCourses,String programType){
        return kiemTra(data,graduation,requiredCourses,programType,false);
    }
    public KetQua kiemTra(HocVuHocBongTheoKySource.DuLieu data,boolean graduation,boolean requiredCourses,String programType,boolean signedPaid){
        return kiemTra(data,graduation,requiredCourses,programType,signedPaid,false);
    }
    public KetQua kiemTra(HocVuHocBongTheoKySource.DuLieu data,boolean graduation,boolean requiredCourses,String programType,boolean signedPaid,boolean optionalTuition){
        if(!Set.of("CN","KS","KHONG_LOC").contains(programType))throw new IllegalArgumentException("Invalid programme filter");
        var errors=new ArrayList<Loi>();var excluded=new ArrayList<Long>();BigDecimal total=BigDecimal.ZERO;
        var members=group(data.thanhVien(),HocVuHocBongTheoKySource.ThanhVien::sinhVienId);
        var academic=group(data.hocVu(),h->h.hocVu().sinhVienId());
        var fees=group(data.hocPhi(),HocVuHocBongTheoKySource.HocPhi::sinhVienId);
        var grades=group(data.diemHocPhan(),pbl6.ctsv.foundation.api.HocVuHocBongSource.DiemHocPhan::sinhVienId);
        var programmes=new HashMap<Long,pbl6.ctsv.foundation.api.HocVuHocBongSource.ChuongTrinh>();
        data.chuongTrinh().forEach(p->{if(programmes.put(p.id(),p)!=null)errors.add(new Loi(null,"program","AMBIGUOUS_PROGRAM"));});
        var studentIds=new HashSet<Long>();
        for(var student:data.sinhVien()){
            long id=student.id();
            if(!studentIds.add(id)){errors.add(new Loi(id,"student","AMBIGUOUS_STUDENT"));continue;}
            if(!student.hienDien())errors.add(new Loi(id,"student","SOURCE_NOT_PRESENT"));
            var roster=members.getOrDefault(id,List.of());
            var money=fees.getOrDefault(id,List.of());
            if(money.size()>1||money.isEmpty()&&!optionalTuition)errors.add(new Loi(id,"tuition",money.isEmpty()?"MISSING_TUITION":"AMBIGUOUS_TUITION"));
            else if(!money.isEmpty()){
                var paid=money.getFirst().hocPhiDaNop();
                if(paid==null&&!optionalTuition||paid!=null&&!signedPaid&&paid.signum()<0)errors.add(new Loi(id,"tuition","INVALID_VALUE"));
                else if(paid!=null)total=total.add(paid);
            }
            var records=academic.getOrDefault(id,List.of());
            if(records.size()!=1){errors.add(new Loi(id,"academic",records.isEmpty()?"MISSING_ACADEMIC":"AMBIGUOUS_ACADEMIC"));continue;}
            var record=records.getFirst();var h=record.hocVu();
            // The academic programme identifies period membership. Keep inconsistent projections visible.
            if(h.chuongTrinhId()==null&&roster.size()!=1)errors.add(new Loi(id,"roster",roster.isEmpty()?"MISSING_PERIOD_MEMBER":"AMBIGUOUS_PERIOD_MEMBER"));
            var programme=h.chuongTrinhId()==null?null:programmes.get(h.chuongTrinhId());
            if(programme==null)errors.add(new Loi(id,"programId","MISSING_PERIOD_PROGRAM"));
            if(h.diemTrungBinhHocBong()==null){excluded.add(id);continue;}
            if(!range(h.diemTrungBinhHocBong(),10))errors.add(new Loi(id,"academicAverage","INVALID_VALUE"));
            String raw=h.diemRenLuyenNguon();
            if(raw==null||!raw.matches("[0-9]{1,3}(\\.[0-9]{1,10})?")||!range(new BigDecimal(raw),100))
                errors.add(new Loi(id,"conductScore",raw==null?"MISSING_VALUE":"INVALID_VALUE"));
            if(graduation&&record.duDieuKienTotNghiep()==null)errors.add(new Loi(id,"graduationEligible","MISSING_VALUE"));
            if(!"KHONG_LOC".equals(programType)&&(programme==null||!Set.of("CN","KS").contains(Objects.toString(programme.loaiChuongTrinh(),""))))
                errors.add(new Loi(id,"programType","INVALID_VALUE"));
            if(requiredCourses){var courses=grades.getOrDefault(id,List.of());
                if(courses.isEmpty())errors.add(new Loi(id,"courses","MISSING_VALUE"));
                else if(courses.stream().anyMatch(g->g.diemNguon()==null||!range(g.diemNguon(),10)))errors.add(new Loi(id,"courseGrade","INVALID_VALUE"));
            }
        }
        var referenced=new HashSet<Long>();referenced.addAll(members.keySet());referenced.addAll(academic.keySet());referenced.addAll(fees.keySet());referenced.addAll(grades.keySet());
        referenced.stream().filter(id->!studentIds.contains(id)).sorted().forEach(id->errors.add(new Loi(id,"student","MISSING_STUDENT")));
        return new KetQua(errors,excluded.stream().sorted().toList(),total);
    }
    private static boolean range(BigDecimal value,int max){return value.signum()>=0&&value.compareTo(BigDecimal.valueOf(max))<=0;}
    private static <T> Map<Long,List<T>> group(List<T> values,ToLongFunction<T> id){var result=new HashMap<Long,List<T>>();values.forEach(v->result.computeIfAbsent(id.applyAsLong(v),k->new ArrayList<>()).add(v));return result;}
}
