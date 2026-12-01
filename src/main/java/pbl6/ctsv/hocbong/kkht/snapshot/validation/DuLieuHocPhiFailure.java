package pbl6.ctsv.hocbong.kkht.snapshot.validation;

import java.util.*;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;

public final class DuLieuHocPhiFailure extends RuntimeException {
    private final int count;private final List<Loi> errors;
    public DuLieuHocPhiFailure(Preview p){
        super("TUITION_DATA_INCOMPLETE");count=p.errorCount();errors=List.copyOf(p.diagnostics());
    }
    public int count(){return count;}public List<Loi> errors(){return errors;}
}
