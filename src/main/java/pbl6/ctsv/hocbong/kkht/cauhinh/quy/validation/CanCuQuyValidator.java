package pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Financial completeness only. Academic eligibility never filters the tuition basis. */
public final class CanCuQuyValidator {
    public record Dong(long studentId, long academicId, long programmeId, long tuitionId, BigDecimal amount) {}
    public record KetQua(List<Dong> rows, BigDecimal total) { public KetQua { rows = List.copyOf(rows); } }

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
