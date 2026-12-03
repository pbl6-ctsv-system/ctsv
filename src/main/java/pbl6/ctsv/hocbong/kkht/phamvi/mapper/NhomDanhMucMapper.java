package pbl6.ctsv.hocbong.kkht.phamvi.mapper;

import java.util.*;
import pbl6.ctsv.foundation.api.NhomHocBongSource;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;

/** Pure metadata grouping. A bad year/path disables its affected group, never a student scan. */
public final class NhomDanhMucMapper {
    public List<LuaChon> map(NhomHocBongSource.DanhMuc data) {
        var years=new HashMap<Integer,Integer>();
        data.khoaHoc().forEach(c->{Integer y=nam(c.namTuyenSinh());if(y!=null)years.merge(y,1,Integer::sum);});
        var result=new ArrayList<LuaChon>();
        for(var major:data.nganh()) {
            var candidates=data.chuongTrinh().stream().filter(p->Objects.equals(p.nganhId(),major.id()))
                .filter(p->!maKy(p.kyBatDauMa())||p.kyBatDauMa().compareTo(data.maHocKy())<=0).toList();
            if(candidates.isEmpty())continue;
            boolean invalidYear=candidates.stream().anyMatch(p->nam(p.namBatDau())==null);
            for(var cohort:data.khoaHoc()) {
                Integer year=nam(cohort.namTuyenSinh());
                var programs=candidates.stream().filter(p->year!=null&&year.equals(nam(p.namBatDau()))).sorted(Comparator.comparingLong(NhomHocBongSource.ChuongTrinh::id)).toList();
                if(programs.isEmpty()&&year!=null&&!invalidYear)continue;
                boolean usable=year!=null&&years.get(year)==1&&!invalidYear&&major.duongDanHienDien()
                    &&major.quocGiaId()!=null&&major.khoaId()!=null&&!programs.isEmpty()
                    &&programs.stream().allMatch(p->p.kyBatDauId()!=null&&p.kyHienDien()&&maKy(p.kyBatDauMa()));
                var group=new Nhom(Long.toString(cohort.id()),cohort.ma(),year,id(major.khoaId()),major.khoaMa(),major.khoaTen(),
                    id(major.quocGiaId()),major.quocGiaMa(),major.quocGiaTen(),Long.toString(major.id()),major.ma(),major.ten(),
                    programs.stream().map(p->new ChuongTrinh(Long.toString(p.id()),p.ma(),p.ten(),p.loai(),id(p.kyBatDauId()),p.kyBatDauMa())).toList());
                result.add(new LuaChon(group,usable,usable?null:"SCOPE_SOURCE_UNAVAILABLE"));
            }
        }
        return result.stream().sorted(Comparator.comparingLong((LuaChon v)->Long.parseLong(v.group().cohortId()))
            .thenComparingLong(v->Long.parseLong(v.group().internalMajorId()))).toList();
    }
    private static Integer nam(String raw) {
        if(raw==null||!raw.strip().matches("[1-9][0-9]{3}"))return null;
        return Integer.valueOf(raw.strip());
    }
    private static boolean maKy(String code){return code!=null&&code.matches("[0-9]{2}(10|20|21)");}
    private static String id(Long id){return id==null?null:Long.toString(id);}
}
