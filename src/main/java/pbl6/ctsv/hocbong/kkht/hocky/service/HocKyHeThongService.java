package pbl6.ctsv.hocbong.kkht.hocky.service;

import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;

/** Foundation-only reader. The authorized caller retains its local transaction. */
public class HocKyHeThongService {
    private final AcademicSemesterSource source;

    public HocKyHeThongService(AcademicSemesterSource source) {
        this.source = source;
    }
    public HocKyHeThongDtos.HocKy doc(long id) {
        return dto(source.findById(id).orElseThrow(() -> new HocBongFailure(404, "NOT_FOUND")));
    }
    public java.util.Map<Long,HocKyHeThongDtos.HocKy> docNhieu(java.util.List<Long> ids){
        var result=new java.util.LinkedHashMap<Long,HocKyHeThongDtos.HocKy>();
        for(int i=0;i<ids.size();i+=1000){
            var batch=ids.subList(i,Math.min(i+1000,ids.size()));
            var rows=source.findByIds(batch);
            for(long id:batch){
                var row=rows.get(id);
                if(row==null)throw new HocBongFailure(404,"NOT_FOUND");
                result.put(id,dto(row));
            }
        }
        return result;
    }
    public java.util.Map<Long,String> academicYears(java.util.List<Long> ids) {
        var codes=source.codesById(ids);
        var result=new java.util.HashMap<Long,String>();
        for(long id:ids){
            if(!codes.containsKey(id))throw new HocBongFailure(404,"NOT_FOUND");
            var period=MaHocKyValidator.period(codes.get(id)).orElse(null);
            result.put(id,period==null?null:period.academicYear());
        }
        return result;
    }
    public HocKyHeThongDtos.Page danhSach(String q, int[] page) {
        var rows = source.findPage(q, page[0], page[1]);
        return new HocKyHeThongDtos.Page(rows.items().stream().map(HocKyHeThongService::dto).toList(),
                rows.page(), rows.size(), rows.totalElements());
    }
    /** Compatibility endpoint: the specialist now chooses the semester explicitly. */
    public HocKyHeThongDtos.MacDinh macDinh() {
        return new HocKyHeThongDtos.MacDinh(null, "MANUAL_SELECTION_REQUIRED");
    }
    private static HocKyHeThongDtos.HocKy dto(AcademicSemesterSource.Semester s) {
        var period = MaHocKyValidator.period(s.code()).orElse(null);
        String reason = null;
        if (!s.present()) reason = "SOURCE_NOT_PRESENT";
        else if (period != null && period.summer()) reason = "SUMMER_MERGED_INTO_SEMESTER_2";
        else if (period == null) reason = "SEMESTER_MAPPING_REQUIRED";
        return new HocKyHeThongDtos.HocKy(Long.toString(s.id()), s.code(), s.name(),
                period == null ? null : period.academicYear(), period == null ? null : period.semesterOrder(),
                s.startDate() == null ? null : s.startDate().toString(),
                s.endDate() == null ? null : s.endDate().toString(), reason == null, reason);
    }
}
