package pbl6.ctsv.hocbong.kkht.dotxet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Saved preparation context in the authenticated caller's local transaction. */
public class ChuanBiDotXetService implements NguCanhChuanBiDotXetAccess {
    private final DotXetRepository repo;
    private final TruyVanDotXetService truyVan;
    private final PhamViService phamVi;
    private final QuyTacApDungAccess quyTac;
    private final List<DauVaoDotXetGuard> guards;
    private final ObjectMapper json;

    public ChuanBiDotXetService(DotXetRepository repo, TruyVanDotXetService truyVan,
            PhamViService phamVi, QuyTacApDungAccess quyTac, List<DauVaoDotXetGuard> guards,
            ObjectMapper json) {
        this.repo=repo;this.truyVan=truyVan;this.phamVi=phamVi;this.quyTac=quyTac;
        this.guards=List.copyOf(guards);this.json=json;
    }

    public ChuanBiDotXetDtos.View doc(long dotXetId) {
        var body=nguCanh(dotXetId,null,false);
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update("hocbong:preparation-context:v1|application/json|identity|".getBytes(StandardCharsets.UTF_8));
            String etag="\""+Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(body)))+"\"";
            return new ChuanBiDotXetDtos.View(body,etag);
        } catch(Exception e) {throw new IllegalStateException("Cannot encode preparation context",e);}
    }

    @Override public ChuanBiDotXetDtos.NguCanh yeuCauHienHanh(long dotXetId, String etagDotXetDuKien) {
        return nguCanh(dotXetId,etagDotXetDuKien,true);
    }

    private ChuanBiDotXetDtos.NguCanh nguCanh(long id,String expected,boolean checkTag) {
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Preparation context requires the caller transaction");
        quyTac.khoaGhi();repo.khoaGhi();
        var current=truyVan.detail(id);
        if(checkTag) HocBongEtagGuard.match(current.etag(),expected);
        var detail=current.body();
        if(!"draft".equals(detail.status())) throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
        guards.forEach(guard->guard.yeuCauDuocSua(id));
        var row=repo.dotXet(id);
        if(row.getInputRevision()==null||row.getInputRevision()<1||row.getPhamViHienTaiId()==null
                ||detail.phienQuyTacId()==null||detail.applyGraduationEligibility()==null||detail.programTypeFilter()==null)
            throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
        var saved=phamVi.version(row.getPhamViHienTaiId());
        if(!(saved instanceof PhamViDtos.ProgramVersion scope)||scope.formatVersion()!=3||scope.groups().isEmpty())
            throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
        // Policy row locking clears the shared persistence context. All returned data is already detached DTO data.
        quyTac.kiemTraLuaChon(Long.parseLong(detail.phienQuyTacId()),detail.applyGraduationEligibility(),detail.programTypeFilter());
        return new ChuanBiDotXetDtos.NguCanh(detail,current.etag(),scope);
    }
}
