package pbl6.ctsv.hocbong.kkht.dotxet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos.*;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.*;
import pbl6.ctsv.hocbong.kkht.hocky.service.*;
import pbl6.ctsv.hocbong.kkht.phamvi.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Canonical draft lane. HocBongAccess owns its single local write transaction including audit. */
public final class DotXetFoundationService {
    private final DotXetRepository repo;private final TruyVanDotXetService legacy;private final PhamViService legacyScope;
    private final DoiChieuHocKyService crosswalk;private final HocKyHeThongService hocKy;private final PhamViFoundationService scope;
    private final QuyTacApDungAccess policy;private final KetQuaXetHoanTatAccess completed;private final List<DauVaoDotXetGuard> guards;
    private final NhatKyHocBongWriter audit;private final ObjectMapper json;private final Clock clock;
    public DotXetFoundationService(DotXetRepository repo,TruyVanDotXetService legacy,PhamViService legacyScope,DoiChieuHocKyService crosswalk,HocKyHeThongService hocKy,PhamViFoundationService scope,QuyTacApDungAccess policy,KetQuaXetHoanTatAccess completed,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter audit,ObjectMapper json,Clock clock){
        this.repo=repo;this.legacy=legacy;this.legacyScope=legacyScope;this.crosswalk=crosswalk;this.hocKy=hocKy;this.scope=scope;this.policy=policy;this.completed=completed;this.guards=List.copyOf(guards);this.audit=audit;this.json=json;this.clock=clock;
    }
    public View doc(long id){
        byte[] version=repo.khoaDotXet(id);var row=repo.dotXet(id);NoiDung body;
        if(row.getHocKyFoundationId()==null){
            var mapping=crosswalk.doiChieu(row.getHocKyId());
            if(mapping.trangThai()!=DoiChieuHocKyService.TrangThai.KHOP)throw new HocBongFailure(409,
                mapping.trangThai()==DoiChieuHocKyService.TrangThai.THIEU_ANH_XA?"SEMESTER_MAPPING_REQUIRED":"SEMESTER_MAPPING_CONFLICT");
            body=new Legacy(""+id,"LEGACY",hocKy.doc(mapping.hocKyFoundationId()),legacy.detail(id).body(),legacyScope.version(row.getPhamViHienTaiId()));
        }else body=new pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos.DotXet(""+id,"FOUNDATION",hocKy.doc(row.getHocKyFoundationId()),row.getNumber(),row.getName(),row.getStatus(),""+row.getCreatedBy(),""+row.getPhienQuyTacId(),row.getApplyGraduationEligibility(),row.getProgramTypeFilter(),row.getInputRevision(),scope.doc(row.getPhamViHienTaiId()));
        return new View(body,tag(id,version,body));
    }
    public Page danhSach(long period,Integer number,int[] page){
        hocKy.doc(period);scope.kyLegacy(period);
        var rows=repo.cacDotTrongKyFoundation(period).stream().filter(r->number==null||r.getNumber().equals(number)).sorted(Comparator.comparing(DotXet::getNumber).thenComparing(DotXet::getId)).toList();
        int first=Math.min(rows.size(),page[0]*page[1]);return new Page(rows.subList(first,Math.min(rows.size(),first+page[1])).stream().map(r->new TomTat(""+r.getId(),""+period,r.getNumber(),r.getName(),r.getStatus(),r.getHocKyFoundationId()==null?"LEGACY":"FOUNDATION")).toList(),page[0],page[1],rows.size());
    }
    public Created tao(CreateV3 c,UUID key,HocBongAccess.Actor actor){
        fence();byte[] hash=hash(c);var prior=repo.timLenhTao(actor.userId(),key);
        if(prior.isPresent()){
            if(!MessageDigest.isEqual(hash,prior.get().getBamLenhTao()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
            return new Created(doc(prior.get().getId()),true);
        }
        var term=hocKy.doc(c.hocKyNguonId());if(!term.selectable())throw new HocBongFailure(409,term.unavailableReason());
        scope.kyLegacy(c.hocKyNguonId());int number=soTiepTheo(c.hocKyNguonId());
        var selected=scope.xacDinh(c.hocKyNguonId(),c.catalogRevision(),c.phamVi());policy.kiemTraLuaChon(c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter());
        var row=new DotXet();row.setHocKyFoundationId(c.hocKyNguonId());row.setNumber(number);
        row.setName(pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.name(term.academicYear(),term.semesterOrder(),number));row.setStatus("draft");row.setCreatedBy(actor.userId());row.setMaLenhTao(key);row.setBamLenhTao(hash);repo.persist(row);
        long id=row.getId();byte[] version=repo.khoaDotXet(id);var now=now();long scopeId=scope.luu(id,1,selected,actor,now);
        repo.changeInputs(id,version,scopeId,c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter(),1);
        var after=doc(id);ghi(actor,"round.created",id,c.hocKyNguonId(),null,after.body(),now);return new Created(after,false);
    }
    public View capNhat(long id,UpdateV3 c,String tag,HocBongAccess.Actor actor){
        fence();var before=doc(id);HocBongEtagGuard.match(before.etag(),tag);
        if(!(before.body() instanceof pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos.DotXet b))throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        if(!"draft".equals(b.status()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");guards.forEach(g->g.yeuCauDuocSua(id));
        long period=Long.parseLong(b.semester().id());byte[] version=repo.khoaDotXet(id);var selected=scope.xacDinh(period,c.catalogRevision(),c.phamVi(),id);
        policy.kiemTraLuaChon(c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter());
        boolean sameScope=b.scope().mode().equals(selected.mode())&&b.scope().catalogRevision().equals(selected.catalogRevision())&&b.scope().groups().equals(scope.nhom(selected));
        boolean sameConfig=b.ruleVersionId().equals(""+c.phienQuyTacId())&&b.applyGraduationEligibility()==c.applyGraduationEligibility()&&b.programTypeFilter().equals(c.programTypeFilter());
        if(sameScope&&sameConfig)return before;
        if(b.inputRevision()==Integer.MAX_VALUE||!sameScope&&b.scope().revision()==Integer.MAX_VALUE)throw new HocBongFailure(409,"ROUND_INPUT_REVISION_EXHAUSTED");
        var now=now();long scopeId=sameScope?Long.parseLong(b.scope().id()):scope.luu(id,b.scope().revision()+1,selected,actor,now);
        repo.changeInputs(id,version,scopeId,c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter(),b.inputRevision()+1);
        var after=doc(id);ghi(actor,"round.inputs-updated",id,period,b,after.body(),now);return after;
    }
    // Versioned writers share the existing policy/round fence and sequence proof invariants.
    void khoaGhi(){fence();}
    int soTiepTheoNhom(long period){scope.kyLegacy(period);return soTiepTheo(period,true);}
    private int soTiepTheo(long period){return soTiepTheo(period,false);}
    private int soTiepTheo(long period,boolean allowGrouped){
        var rows=repo.cacDotTrongKyFoundation(period);var numbers=new HashSet<Integer>();
        for(var r:rows){
            if(!numbers.add(r.getNumber()))throw new HocBongFailure(409,"SEMESTER_MAPPING_CONFLICT");
            int format=r.getHocKyFoundationId()==null?3:4;
            if(r.getPhamViHienTaiId()!=null&&legacyScope.formatVersion(r.getPhamViHienTaiId())==5){
                if(!allowGrouped)throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
                format=5;
            }
            if(r.getInputRevision()<1||r.getPhamViHienTaiId()==null||legacyScope.formatVersion(r.getPhamViHienTaiId())!=format||r.getPhienQuyTacId()==null||r.getApplyGraduationEligibility()==null||r.getProgramTypeFilter()==null)throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
        }
        if(rows.isEmpty())return 1;var last=rows.getFirst();if(last.getNumber()==Integer.MAX_VALUE)throw new HocBongFailure(409,"ROUND_NUMBER_EXHAUSTED");
        var proof=completed.lanHoanTatMoiNhat(last.getId()).orElseThrow(()->new HocBongFailure(409,"ROUND_SEQUENCE_NOT_READY"));
        if(!proof.matches(last.getId(),last.getPhamViHienTaiId(),last.getInputRevision()))throw new HocBongFailure(409,"ROUND_SEQUENCE_NOT_READY");return last.getNumber()+1;
    }
    public void yeuCauCungKy(long round,long period){if(!Objects.equals(repo.dotXet(round).getHocKyFoundationId(),period))throw HocBongFailure.invalid("roundId");}
    private void fence(){policy.khoaGhi();repo.khoaGhi();}
    private byte[] hash(CreateV3 c){try{return MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of("hocbong:foundation-input:1",c)));}catch(Exception e){throw new IllegalStateException(e);}}
    private String tag(long id,byte[] version,NoiDung body){try{var hash=MessageDigest.getInstance("SHA-256");hash.update(("hocbong:foundation-round:1:"+id+"|").getBytes(StandardCharsets.UTF_8));hash.update(version);return "\""+Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest(json.writeValueAsBytes(body)))+"\"";}catch(Exception e){throw new IllegalStateException(e);}}
    private OffsetDateTime now(){return OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
    private void ghi(HocBongAccess.Actor actor,String action,long id,long period,Object before,Object after,OffsetDateTime now){audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_dot_xet",id,"foundation-semester:"+period,action,before,after,now,UUID.randomUUID()));}
}
