package pbl6.ctsv.hocbong.kkht.hocphi.service;

import java.util.HashSet;
import java.util.Objects;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.kkht.hocphi.api.NguonHocPhiAccess;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.*;

/** External source call boundary; deliberately has no default/stub Spring provider. */
public final class HocPhiSourceService {
    private final NguonHocPhiAccess source;
    public HocPhiSourceService(NguonHocPhiAccess source) {this.source=Objects.requireNonNull(source);}
    public LoNguon doc(YeuCau yeuCau) {
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Leave the SQL transaction before calling the tuition source");
        if(yeuCau==null||yeuCau.hocKyNguonId()<1)throw new IllegalArgumentException("Invalid tuition source request");
        var ids=new HashSet<Long>();
        for(var sv:yeuCau.sinhVien())
            if(sv.id()<1||sv.chuongTrinhId()<1||!ids.add(sv.id()))throw new IllegalArgumentException("Invalid selected student identity");
        var result=source.doc(yeuCau);
        if(result==null)throw new IllegalStateException("Tuition source returned no response");
        return result;
    }
}
