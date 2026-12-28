package pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Financial completeness only. Academic eligibility never filters the tuition basis. */
public final class CanCuQuyValidator {
    public record Dong(long studentId, long academicId, long programmeId, Long tuitionId, BigDecimal amount) {}
    public record BoQua(String studentId,String mssv,List<String> reasons) {
        public BoQua { reasons=List.copyOf(reasons); }
    }
    public record KetQua(List<Dong> rows, BigDecimal total,List<BoQua> excludedStudents) {
        public KetQua { rows = List.copyOf(rows);excludedStudents=List.copyOf(excludedStudents); }
        public KetQua(List<Dong> rows,BigDecimal total){this(rows,total,List.of());}
    }
    /** Route by academic membership only. Keep all academic rows of a member for ambiguity checks. */
    public Map<Long,KetQua> theoNhom(DuLieu page,Map<Long,Set<Long>> groups,Map<Long,Long> programmeGroup){
        var members=new HashMap<Long,Set<Long>>();
        for(var fact:page.hocVu()){
            var row=fact.hocVu();if(row.chuongTrinhId()==null)continue;
            var key=programmeGroup.get(row.chuongTrinhId());
            if(key!=null)members.computeIfAbsent(key,x->new LinkedHashSet<>()).add(row.sinhVienId());
        }
        var students=group(page.sinhVien(),SinhVien::id);
        var academic=group(page.hocVu(),h->h.hocVu().sinhVienId());
        var fees=group(page.hocPhi(),HocPhi::sinhVienId);
        var programmes=group(page.chuongTrinh(),p->p.id());
        var result=new HashMap<Long,KetQua>();
        members.forEach((key,ids)->{
            var scope=groups.get(key);
            var data=new DuLieu(page.hocKyId(),page.phienDuLieu(),List.of(),select(students,ids),
                select(programmes,scope),select(academic,ids),select(fees,ids),List.of());
            result.put(key,kiemTraChoQuy(data,scope));
        });
        return result;
    }
    private static <T> List<T> select(Map<Long,List<T>> values,Set<Long> ids){
        var result=new ArrayList<T>();
        for(long id:ids)result.addAll(values.getOrDefault(id,List.of()));
        return result;
    }
    /** New fund policy; legacy run validation remains strict through kiemTra(). */
    public KetQua kiemTraChoQuy(DuLieu data,Set<Long> programmes){
        if(data==null)throw invalid();
        var metadata=new HashSet<Long>();for(var p:data.chuongTrinh())if(!metadata.add(p.id()))throw invalid();
        if(!metadata.equals(programmes))throw invalid();
        // Source monetary corruption remains a hard error, even on a student excluded for another reason.
        for(var fee:data.hocPhi())if(fee.hocPhiDaNop()!=null){try{
            if(fee.hocPhiDaNop().setScale(10,RoundingMode.UNNECESSARY).precision()>35)throw invalid();
        }catch(ArithmeticException e){throw invalid();}}
        var students=group(data.sinhVien(),SinhVien::id);
        var academics=group(data.hocVu(),h->h.hocVu().sinhVienId());
        var fees=group(data.hocPhi(),HocPhi::sinhVienId);
        var academicIds=group(data.hocVu(),h->h.hocVu().id());var feeIds=group(data.hocPhi(),HocPhi::id);
        var ids=new TreeSet<Long>();ids.addAll(students.keySet());ids.addAll(academics.keySet());ids.addAll(fees.keySet());
        data.thanhVien().forEach(m->ids.add(m.sinhVienId()));
        var rows=new ArrayList<Dong>();var skipped=new ArrayList<BoQua>();var total=BigDecimal.ZERO;
        for(long id:ids){
            if(id<=0)throw invalid();
            var ss=students.getOrDefault(id,List.of());var aa=academics.getOrDefault(id,List.of());var ff=fees.getOrDefault(id,List.of());
            var reasons=new TreeSet<String>();
            if(ss.isEmpty())reasons.add("MISSING_STUDENT");
            else if(ss.size()!=1)reasons.add("AMBIGUOUS_STUDENT");
            else if(!ss.getFirst().hienDien())reasons.add("SOURCE_NOT_PRESENT");
            if(aa.isEmpty())reasons.add("MISSING_ACADEMIC");
            else if(aa.size()!=1||aa.stream().anyMatch(h->academicIds.get(h.hocVu().id()).size()!=1))reasons.add("AMBIGUOUS_ACADEMIC");
            if(aa.stream().anyMatch(h->h.hocVu().chuongTrinhId()==null||!programmes.contains(h.hocVu().chuongTrinhId())))reasons.add("INVALID_PERIOD_PROGRAMME");
            if(ff.isEmpty())reasons.add("MISSING_TUITION");
            else if(ff.size()!=1||ff.stream().anyMatch(f->feeIds.get(f.id()).size()!=1))reasons.add("AMBIGUOUS_TUITION");
            if(ff.stream().anyMatch(f->f.hocPhiDaNop()==null))reasons.add("NULL_PAID_TUITION");
            if(!reasons.isEmpty()){skipped.add(new BoQua(Long.toString(id),ss.size()==1?ss.getFirst().mssv():null,List.copyOf(reasons)));continue;}
            var a=aa.getFirst().hocVu();var f=ff.getFirst();
            rows.add(new Dong(id,a.id(),a.chuongTrinhId(),f.id(),f.hocPhiDaNop()));total=total.add(f.hocPhiDaNop());
        }
        return new KetQua(rows,total,skipped);
    }
    private static <T> Map<Long,List<T>> group(List<T> values,java.util.function.ToLongFunction<T> key){
        var result=new HashMap<Long,List<T>>();for(var v:values)result.computeIfAbsent(key.applyAsLong(v),k->new ArrayList<>()).add(v);return result;
    }

    /** FULL-4 keeps every academically identified student, including a zero contribution without a fee row. */
    public KetQua kiemTraChoLanXet(DuLieu data,Set<Long> programmes){
        var checked=kiemTraChoQuy(data,programmes);
        if(checked.excludedStudents().stream().anyMatch(s->!Set.of("MISSING_TUITION","NULL_PAID_TUITION").containsAll(s.reasons())))throw invalid();
        var academics=group(data.hocVu(),h->h.hocVu().sinhVienId());var fees=group(data.hocPhi(),HocPhi::sinhVienId);
        var rows=new ArrayList<>(checked.rows());
        for(var skipped:checked.excludedStudents()){
            long id=Long.parseLong(skipped.studentId());var a=academics.get(id).getFirst().hocVu();var ff=fees.getOrDefault(id,List.of());
            rows.add(new Dong(id,a.id(),a.chuongTrinhId(),ff.isEmpty()?null:ff.getFirst().id(),BigDecimal.ZERO));
        }
        rows.sort(Comparator.comparingLong(Dong::studentId));return new KetQua(rows,checked.total(),checked.excludedStudents());
    }

    public KetQua kiemTra(DuLieu data, Set<Long> programmes) {
        return kiemTra(data,programmes,true);
    }
    public KetQua kiemTra(DuLieu data, Set<Long> programmes, boolean signedPaid) {
        if (data == null) throw invalid();
        var programmeIds = new HashSet<Long>();
        for (var p : data.chuongTrinh()) if (!programmeIds.add(p.id())) throw invalid();
        if (!programmeIds.equals(programmes)) throw invalid();
        var students = new TreeMap<Long, SinhVien>();
        for (var s : data.sinhVien()) if (!s.hienDien() || students.put(s.id(), s) != null) throw invalid();
        var academics = new HashMap<Long, HocVu>();
        var academicIds = new HashSet<Long>();
        for (var h : data.hocVu()) {
            var a = h.hocVu();
            if (!students.containsKey(a.sinhVienId()) || a.chuongTrinhId() == null
                    || !programmes.contains(a.chuongTrinhId()) || !academicIds.add(a.id())
                    || academics.put(a.sinhVienId(), h) != null) throw invalid();
        }
        for (var member : data.thanhVien()) {
            var a = academics.get(member.sinhVienId());
            // A membership projection cannot override the programme from the academic record.
            if (a == null) throw invalid();
        }
        var fees = new HashMap<Long, HocPhi>();
        var feeIds = new HashSet<Long>();
        for (var fee : data.hocPhi()) {
            if (!students.containsKey(fee.sinhVienId()) || !feeIds.add(fee.id())
                    || fees.put(fee.sinhVienId(), fee) != null || fee.hocPhiDaNop() == null
                    || !signedPaid && fee.hocPhiDaNop().signum() < 0) throw invalid();
            try { fee.hocPhiDaNop().setScale(10, RoundingMode.UNNECESSARY); }
            catch (ArithmeticException e) { throw invalid(); }
        }
        var rows = new ArrayList<Dong>();
        var total = BigDecimal.ZERO;
        for (long id : students.keySet()) {
            var a = academics.get(id); var f = fees.get(id);
            if (a == null || f == null) throw invalid();
            rows.add(new Dong(id, a.hocVu().id(), a.hocVu().chuongTrinhId(), f.id(), f.hocPhiDaNop()));
            total = total.add(f.hocPhiDaNop());
        }
        return new KetQua(rows, total);
    }
    private static HocBongFailure invalid() { return new HocBongFailure(409, "FUND_SOURCE_INVALID"); }
}
