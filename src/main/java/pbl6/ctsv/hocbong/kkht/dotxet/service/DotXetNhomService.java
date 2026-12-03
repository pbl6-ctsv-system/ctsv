package pbl6.ctsv.hocbong.kkht.dotxet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Versioned group writer. HocBongAccess owns its single local transaction including audit. */
public final class DotXetNhomService {
    private final DotXetRepository repo;
    private final PhamViRepository scopes;
    private final DotXetFoundationService canonical;
    private final HocKyHeThongService hocKy;
    private final PhamViNhomService scope;
    private final QuyTacApDungAccess policy;
    private final List<DauVaoDotXetGuard> guards;
    private final NhatKyHocBongWriter audit;
    private final ObjectMapper json;
    private final Clock clock;
    public DotXetNhomService(DotXetRepository repo,PhamViRepository scopes,DotXetFoundationService canonical,HocKyHeThongService hocKy,
            PhamViNhomService scope,QuyTacApDungAccess policy,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter audit,ObjectMapper json,Clock clock) {
        this.repo=repo;this.scopes=scopes;this.canonical=canonical;this.hocKy=hocKy;this.scope=scope;this.policy=policy;
        this.guards=List.copyOf(guards);this.audit=audit;this.json=json;this.clock=clock;
    }
    public View doc(long id) {
        byte[] version=repo.khoaDotXet(id);var row=repo.dotXet(id);NoiDung body;
        if(row.getHocKyFoundationId()==null||row.getPhamViHienTaiId()==null||scopes.phamVi(row.getPhamViHienTaiId()).getFormatVersion()!=5) {
            body=new Legacy(Long.toString(id),"LEGACY",canonical.doc(id).body());
        }else body=new pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.DotXet(Long.toString(id),"GROUPED",hocKy.doc(row.getHocKyFoundationId()),row.getNumber(),row.getName(),row.getStatus(),
            row.getCreatedBy().toString(),row.getPhienQuyTacId().toString(),row.getApplyGraduationEligibility(),row.getProgramTypeFilter(),row.getInputRevision(),scope.doc(row.getPhamViHienTaiId()));
        return new View(body,tag(id,version,body));
    }
    public Page danhSach(long period,Integer number,int[] page) {
        var old=canonical.danhSach(period,number,page);
        return new Page(old.items().stream().map(i->{var row=repo.dotXet(Long.parseLong(i.id()));
            boolean grouped=row.getPhamViHienTaiId()!=null&&scopes.phamVi(row.getPhamViHienTaiId()).getFormatVersion()==5;
            return new TomTat(i.id(),i.semesterId(),i.number(),i.name(),i.status(),grouped?"GROUPED":"LEGACY");
        }).toList(),old.page(),old.size(),old.totalElements());
    }
    public Created tao(Tao command,UUID request,HocBongAccess.Actor actor) {
        canonical.khoaGhi();byte[] hash=hash(command);var prior=repo.timLenhTao(actor.userId(),request);
        if(prior.isPresent()) {
            if(!MessageDigest.isEqual(hash,prior.get().getBamLenhTao()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
            return new Created(doc(prior.get().getId()),true);
        }
        var term=hocKy.doc(command.semesterId());if(!term.selectable())throw new HocBongFailure(409,term.unavailableReason());
        int number=canonical.soTiepTheoNhom(command.semesterId());
        var selected=scope.xacDinh(command.semesterId(),command.catalogRevision(),command.scope(),null);
        policy.kiemTraLuaChon(command.ruleVersionId(),command.applyGraduationEligibility(),command.programTypeFilter());
        var row=new DotXet();row.setHocKyFoundationId(command.semesterId());row.setNumber(number);
        row.setName(DauVaoDotXetValidator.name(term.academicYear(),term.semesterOrder(),number));row.setStatus("draft");row.setCreatedBy(actor.userId());
        row.setMaLenhTao(request);row.setBamLenhTao(hash);repo.persist(row);
        long id=row.getId();byte[] version=repo.khoaDotXet(id);var now=now();long scopeId=scope.luu(id,1,selected,actor,now);
        repo.changeInputs(id,version,scopeId,command.ruleVersionId(),command.applyGraduationEligibility(),command.programTypeFilter(),1);
        var after=doc(id);ghi(actor,"round.created",id,command.semesterId(),null,after.body(),now);return new Created(after,false);
    }
    public View capNhat(long id,Sua command,String etag,HocBongAccess.Actor actor) {
        canonical.khoaGhi();var before=doc(id);HocBongEtagGuard.match(before.etag(),etag);
        var row=repo.dotXet(id);
        if(row.getHocKyFoundationId()==null)throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        if(!"draft".equals(row.getStatus()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");guards.forEach(g->g.yeuCauDuocSua(id));
        long period=row.getHocKyFoundationId();byte[] version=repo.khoaDotXet(id);
        var selected=scope.xacDinh(period,command.catalogRevision(),command.scope(),id);
        policy.kiemTraLuaChon(command.ruleVersionId(),command.applyGraduationEligibility(),command.programTypeFilter());
        var oldScope=scopes.phamVi(row.getPhamViHienTaiId());
        boolean sameScope=before.body() instanceof pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.DotXet body
            &&body.scope().catalogRevision().equals(selected.revision())&&body.scope().groups().equals(selected.groups());
        boolean sameConfig=row.getPhienQuyTacId()==command.ruleVersionId()&&row.getApplyGraduationEligibility()==command.applyGraduationEligibility()&&row.getProgramTypeFilter().equals(command.programTypeFilter());
        if(sameScope&&sameConfig)return before;
        if(row.getInputRevision()==Integer.MAX_VALUE||!sameScope&&oldScope.getRevision()==Integer.MAX_VALUE)throw new HocBongFailure(409,"ROUND_INPUT_REVISION_EXHAUSTED");
        var now=now();long scopeId=sameScope?oldScope.getId():scope.luu(id,oldScope.getRevision()+1,selected,actor,now);
        repo.changeInputs(id,version,scopeId,command.ruleVersionId(),command.applyGraduationEligibility(),command.programTypeFilter(),row.getInputRevision()+1);
        var after=doc(id);ghi(actor,"round.inputs-updated",id,period,before.body(),after.body(),now);return after;
    }
    public void yeuCauCungKy(long round,long period){canonical.yeuCauCungKy(round,period);}
    /** Catalogue changes must not silently turn an accepted all-programme group into a subset. */
    public void kiemTraNhomTheoNguon(pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos.DotXet round){
        var available=scope.khaDung(Long.parseLong(round.semester().id()),Long.parseLong(round.id())).items();
        for(var group:round.scope().groups())if(available.stream().noneMatch(a->a.selectable()&&a.group().equals(group)))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
    }
    void khoaGhi(){canonical.khoaGhi();}
    private byte[] hash(Tao command){try{return MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of("hocbong:group-input:1",command)));}catch(Exception e){throw new IllegalStateException(e);}}
    private String tag(long id,byte[] version,NoiDung body){try{var h=MessageDigest.getInstance("SHA-256");h.update(("hocbong:group-round:1:"+id+"|").getBytes(StandardCharsets.UTF_8));h.update(version);
        return "\""+Base64.getUrlEncoder().withoutPadding().encodeToString(h.digest(json.writeValueAsBytes(body)))+"\"";}catch(Exception e){throw new IllegalStateException(e);}}
    private OffsetDateTime now(){return OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
    private void ghi(HocBongAccess.Actor actor,String action,long id,long period,Object before,Object after,OffsetDateTime now){
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_dot_xet",id,"foundation-semester:"+period,action,before,after,now,UUID.randomUUID()));
    }
}
