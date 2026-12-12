package pbl6.ctsv.hocbong.kkht.dotxet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Saved metadata context only; no Foundation fact read, root touch or input publication. */
public final class ChuanBiNhomService implements NguCanhNhomDotXetAccess {
    private final DotXetNhomService rounds;private final QuyTacApDungAccess policy;
    private final List<DauVaoDotXetGuard> guards;private final ObjectMapper json;
    public ChuanBiNhomService(DotXetNhomService rounds,QuyTacApDungAccess policy,List<DauVaoDotXetGuard> guards,ObjectMapper json){
        this.rounds=rounds;this.policy=policy;this.guards=List.copyOf(guards);this.json=json;
    }
    public ChuanBiNhomDtos.View doc(long id){
        var body=context(id,null,false);
        try{var hash=MessageDigest.getInstance("SHA-256");hash.update("hocbong:group-preparation:1|".getBytes(StandardCharsets.UTF_8));
            return new ChuanBiNhomDtos.View(body,"\""+Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest(json.writeValueAsBytes(body)))+"\"");
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint group context",e);}
    }
    @Override public ChuanBiNhomDtos.NguCanh yeuCauHienHanh(long id,String tag){return context(id,tag,true);}
    private ChuanBiNhomDtos.NguCanh context(long id,String tag,boolean match){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Group context requires caller transaction");
        rounds.khoaGhi();var view=rounds.doc(id);if(match)HocBongEtagGuard.match(view.etag(),tag);
        if(!(view.body() instanceof DotXetNhomDtos.DotXet round))throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        if(!"draft".equals(round.status()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
        guards.forEach(g->g.yeuCauDuocSua(id));
        if(round.inputRevision()<1||round.scope().groups().isEmpty())throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
        policy.kiemTraLuaChon(Long.parseLong(round.ruleVersionId()),round.applyGraduationEligibility(),round.programTypeFilter());
        rounds.kiemTraNhomTheoNguon(round);
        return new ChuanBiNhomDtos.NguCanh(round,view.etag(),round.scope());
    }
}
