package pbl6.ctsv.hocbong.kkht.hocvu.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocvu.dto.DuLieuTheoKyDtos.*;
import pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;

/** Live local read/diagnostics. No input repository, writer, audit, assessment or network. */
public final class DuLieuTheoKyService {
    public static final String KHONG_XET="Không xét: chưa có điểm trung bình học bổng";
    private final NguCanhNhomDotXetAccess contexts;private final HocVuHocBongTheoKySource source;
    private final QuyTacApDungAccess policy;private final PhamViNhomService catalogue;
    public DuLieuTheoKyService(NguCanhNhomDotXetAccess contexts,HocVuHocBongTheoKySource source,QuyTacApDungAccess policy,PhamViNhomService catalogue){
        this.contexts=contexts;this.source=source;this.policy=policy;this.catalogue=catalogue;
    }
    public KetQua doc(long round,String tag,int[] page,Boolean notAssessed){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Period facts require caller transaction");
        var context=contexts.yeuCauHienHanh(round,tag);var r=context.dotXet();long semester=Long.parseLong(r.semester().id());
        var available=catalogue.khaDung(semester,round);var selected=new TreeMap<Long,Nhom>();
        for(var group:context.phamVi().groups()){
            var current=available.items().stream().filter(i->i.group().cohortId().equals(group.cohortId())&&i.group().internalMajorId().equals(group.internalMajorId())).findFirst();
            if(current.isEmpty()||!current.get().selectable()||!current.get().group().nationalMajorId().equals(group.nationalMajorId())
                ||!Objects.equals(current.get().group().facultyId(),group.facultyId())||!ids(current.get().group()).equals(ids(group)))throw changed();
            for(var programme:group.programmes())if(selected.put(Long.parseLong(programme.id()),group)!=null)throw changed();
        }
        var rule=policy.chup(Long.parseLong(r.ruleVersionId()));var data=source.doc(semester,List.copyOf(selected.keySet()));
        if(data==null||data.hocKyId()!=semester||!revision(data.phienDuLieu()))throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var seen=new HashSet<Long>();
        // Hierarchy was checked through internal-major catalogue above, not the optional direct CTDT national FK.
        for(var programme:data.chuongTrinh())if(!seen.add(programme.id())||!selected.containsKey(programme.id()))throw changed();
        if(!seen.equals(selected.keySet()))throw changed();
        var checked=new DuLieuTheoKyValidator().kiemTra(data,r.applyGraduationEligibility(),rule.dieuKien().contains("COURSE_FINAL_GRADE_MIN"),r.programTypeFilter());
        var errors=checked.loi().stream().sorted(Comparator.comparing((DuLieuTheoKyValidator.Loi e)->e.sinhVienId()==null?0L:e.sinhVienId()).thenComparing(DuLieuTheoKyValidator.Loi::truong).thenComparing(DuLieuTheoKyValidator.Loi::ma)).toList();
        var academics=data.hocVu().stream().collect(java.util.stream.Collectors.groupingBy(h->h.hocVu().sinhVienId()));
        var tuitions=data.hocPhi().stream().collect(java.util.stream.Collectors.groupingBy(HocVuHocBongTheoKySource.HocPhi::sinhVienId));
        var courseCounts=data.diemHocPhan().stream().collect(java.util.stream.Collectors.groupingBy(HocVuHocBongSource.DiemHocPhan::sinhVienId,java.util.stream.Collectors.counting()));
        var rows=new ArrayList<SinhVien>();var excluded=new HashSet<>(checked.khongXet());var unique=new HashSet<Long>();
        for(var student:data.sinhVien().stream().sorted(Comparator.comparingLong(HocVuHocBongTheoKySource.SinhVien::id)).toList()){
            if(!unique.add(student.id()))continue;
            var records=academics.getOrDefault(student.id(),List.of());var h=records.size()==1?records.getFirst():null;
            Long programme=h==null?null:h.hocVu().chuongTrinhId();var group=programme==null?null:selected.get(programme);
            var fees=tuitions.getOrDefault(student.id(),List.of());var fee=fees.size()==1?fees.getFirst().hocPhiDaNop():null;
            int courses=courseCounts.getOrDefault(student.id(),0L).intValue();
            rows.add(new SinhVien(Long.toString(student.id()),student.mssv(),student.hoTen(),programme==null?null:programme.toString(),group==null?null:group.cohortId(),group==null?null:group.internalMajorId(),
                h==null?null:money(h.hocVu().diemTrungBinhHocBong()),h==null?null:conduct(h.hocVu().diemRenLuyenNguon()),h==null?null:h.duDieuKienTotNghiep(),money(fee),courses,excluded.contains(student.id())?KHONG_XET:null));
        }
        boolean completeMoney=errors.stream().noneMatch(e->Set.of("tuition","student","program","programId","roster","academic").contains(e.truong()));
        var filtered=rows.stream().filter(s->notAssessed==null||notAssessed==(s.notAssessedReason()!=null)).toList();int first=(int)Math.min(filtered.size(),(long)page[0]*page[1]);
        return new KetQua(context,data.phienDuLieu(),checked.hopLe(),rows.size(),excluded.size(),data.diemHocPhan().size(),completeMoney?money(checked.tongHocPhi()):null,
            errors.size(),errors.stream().limit(100).map(e->new Loi(e.sinhVienId()==null?null:e.sinhVienId().toString(),e.truong(),e.ma())).toList(),filtered.subList(first,Math.min(filtered.size(),first+page[1])),page[0],page[1],filtered.size());
    }
    private static Set<String> ids(Nhom group){return group.programmes().stream().map(p->p.id()).collect(java.util.stream.Collectors.toSet());}
    private static boolean revision(String value){try{return value!=null&&value.length()==43&&Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(value)).equals(value);}catch(IllegalArgumentException e){return false;}}
    private static String money(BigDecimal value){return value==null?null:value.stripTrailingZeros().toPlainString();}
    private static String conduct(String raw){return raw!=null&&raw.matches("[0-9]{1,3}(\\.[0-9]{1,10})?")?money(new BigDecimal(raw)):null;}
    private static HocBongFailure changed(){return new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");}
}
