package pbl6.ctsv.hocbong.kkht.snapshot.validation;

import java.util.List;

/** Bounded, whitelisted input diagnostics, distinct from SQL/provider failures. */
public final class DuLieuHocVuFailure extends RuntimeException {
    private final List<HocVuSnapshotValidator.Loi> errors;private final int errorCount;
    public DuLieuHocVuFailure(HocVuSnapshotValidator.KetQua result){super("ACADEMIC_DATA_INCOMPLETE");errors=result.loi();errorCount=result.errorCount();}
    public List<HocVuSnapshotValidator.Loi> errors(){return errors;}
    public int errorCount(){return errorCount;}
}
