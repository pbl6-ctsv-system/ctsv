package pbl6.ctsv.hocbong.kkht.snapshot.validation;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import pbl6.ctsv.foundation.api.HocVuHocBongSource.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess.BanChup;

/** Pure checks of required academic inputs; does not decide eligibility or award amounts. */
public final class HocVuSnapshotValidator {
    public static final String KHONG_XET="Không xét: chưa có điểm trung bình học bổng";
    public record BoSung(Boolean totNghiep,String nguon,OffsetDateTime moc) {}
    public record Loi(String studentId,String field,String code) {}
    public record SinhVienDaKiem(SinhVien sinhVien,HocVu hocVu,BigDecimal drl,BoSung boSung,List<DiemHocPhan> hocPhan,String lyDo) {
        public SinhVienDaKiem {hocPhan=List.copyOf(hocPhan);}
    }
    public record KetQua(List<SinhVienDaKiem> sinhVien,List<Loi> loi,int errorCount){
        public KetQua {sinhVien=List.copyOf(sinhVien);loi=List.copyOf(loi);}
    }
    public KetQua kiemTra(DuLieu data,BanChup rule,boolean graduation,String type,Map<Long,BoSung> boSung){
        var errors=new Errors();var rows=new ArrayList<SinhVienDaKiem>();
        var academic=data.hocVu().stream().collect(java.util.stream.Collectors.groupingBy(HocVu::sinhVienId));
        var grades=data.diemHocPhan().stream().collect(java.util.stream.Collectors.groupingBy(DiemHocPhan::sinhVienId));
        for(var student:data.sinhVien().stream().sorted(Comparator.comparingLong(SinhVien::id)).toList()){
            var records=academic.getOrDefault(student.id(),List.of());
            if(records.size()!=1){errors.add(student.id(),"academic",records.isEmpty()?"MISSING_ACADEMIC":"AMBIGUOUS_ACADEMIC");continue;}
            var record=records.getFirst();var average=record.diemTrungBinhHocBong();
            if(record.chuongTrinhId()!=null&&record.chuongTrinhId()!=student.chuongTrinhId())errors.add(student.id(),"programId","PROGRAM_MISMATCH");
            var courses=grades.getOrDefault(student.id(),List.of()).stream().sorted(Comparator.comparingLong(DiemHocPhan::id)).toList();
            var additional=boSung.getOrDefault(student.id(),new BoSung(null,null,null));
            var conduct=decimal(record.diemRenLuyenNguon());
            if(average!=null){
                if(!range(average,10))errors.add(student.id(),"academicAverage","INVALID_VALUE");
                if(conduct==null||!range(conduct,100))errors.add(student.id(),"conductScore",record.diemRenLuyenNguon()==null?"MISSING_VALUE":"INVALID_VALUE");
                if(graduation&&additional.totNghiep()==null)errors.add(student.id(),"graduationEligible","MISSING_VALUE");
                if(!"KHONG_LOC".equals(type)&&!Set.of("CN","KS").contains(Objects.toString(student.loaiChuongTrinh(),"")))errors.add(student.id(),"programType","INVALID_VALUE");
                if(rule.dieuKien().contains("COURSE_FINAL_GRADE_MIN")){
                    if(courses.isEmpty())errors.add(student.id(),"courses","MISSING_VALUE");
                    if(courses.stream().anyMatch(r->r.diemNguon()==null||!range(r.diemNguon(),10)))errors.add(student.id(),"courseGrade","INVALID_VALUE");
                }
            }
            rows.add(new SinhVienDaKiem(student,record,conduct,additional,courses,average==null?KHONG_XET:null));
        }
        return new KetQua(rows,errors.values,errors.count);
    }
    private static BigDecimal decimal(String raw){
        if(raw==null||!raw.matches("[0-9]{1,3}(\\.[0-9]{1,10})?"))return null;
        return new BigDecimal(raw);
    }
    private static boolean range(BigDecimal value,int max){return value.signum()>=0&&value.compareTo(BigDecimal.valueOf(max))<=0;}
    private static final class Errors {
        int count;final List<Loi> values=new ArrayList<>();
        void add(long id,String field,String code){count++;if(values.size()<100)values.add(new Loi(Long.toString(id),field,code));}
    }
}
