package pbl6.ctsv.hocbong.kkht.dotxet.service;

import pbl6.ctsv.hocbong.kkht.dotxet.idempotency.YDinhTaoDotXetHasher;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.mapper.DotXetMapper;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

import java.time.*;
import java.util.*;

/** Atomic creation/update of round inputs; HocBongAccess owns the surrounding transaction. */
public class DauVaoDotXetService {
    private final DotXetRepository repo;
    private final HocKyRepository hocKyRepo;
    private final HocKyService hocKy;
    private final TruyVanDotXetService truyVanDotXet;
    private final PhamViService phamVi;
    private final KetQuaXetHoanTatAccess completed;
    private final NhatKyHocBongWriter nhatKy;
    private final QuyTacApDungAccess policy;
    private final List<DauVaoDotXetGuard> inputGuards;
    private final Clock clock;
    public DauVaoDotXetService(DotXetRepository repo,TruyVanDotXetService truyVanDotXet,HocKyRepository hocKyRepo,HocKyService hocKy,PhamViService phamVi,KetQuaXetHoanTatAccess completed,
            QuyTacApDungAccess policy,List<DauVaoDotXetGuard> guards,NhatKyHocBongWriter nhatKy,Clock clock){
        this.repo=repo;this.hocKyRepo=hocKyRepo;this.hocKy=hocKy;this.truyVanDotXet=truyVanDotXet;this.phamVi=phamVi;this.completed=completed;this.nhatKy=nhatKy;this.policy=policy;this.inputGuards=List.copyOf(guards);this.clock=clock;
    }

    /** Historical replay only: fresh legacy creation requires contract upgrade. */
    public DotXetDtos.Created create(DauVaoDotXetValidator.Create command,UUID key,HocBongAccess.Actor actor) {
        repo.khoaGhi();
        var prior=repo.timLenhTao(actor.userId(),key).orElseThrow(()->new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED"));
        if(!java.security.MessageDigest.isEqual(prior.getBamLenhTao(),YDinhTaoDotXetHasher.bamYDinh03(command))) throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
        return new DotXetDtos.Created(truyVanDotXet.detail(prior.getId()),true);
    }
    public DotXetDtos.View update(long id,DauVaoDotXetValidator.Update command,String tag,HocBongAccess.Actor actor) {
        repo.khoaGhi();var before=truyVanDotXet.detail(id);HocBongEtagGuard.match(before.etag(),tag);
        if(!"draft".equals(repo.dotXet(id).getStatus())) throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
        throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
    }
    public DotXetDtos.Created tao(DauVaoDotXetValidator.CreateV3 c,UUID key,HocBongAccess.Actor actor){
        khoaGhiDauVao();byte[] hash=YDinhTaoDotXetHasher.bamYDinh05(c.hocKyNguonId(),c.catalogRevision(),c.phamVi(),c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter());
        var prior=repo.timLenhTao(actor.userId(),key);
        if(prior.isPresent()){
            if(!java.security.MessageDigest.isEqual(prior.get().getBamLenhTao(),hash))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
            return new DotXetDtos.Created(truyVanDotXet.detail(prior.get().getId()),true);
        }
        if(repo.coDotFoundation(c.hocKyNguonId()))throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        var term=hocKy.yeuCauHocKyKhaDung(c.hocKyNguonId());
        var hocKy=hocKyRepo.hocKyTheoNienKy(term.academicYear(),term.semesterOrder()).orElse(null);
        int number=hocKy==null?1:soTiepTheo(hocKy.getId());
        var resolved=phamVi.xacDinhPhamVi(c.hocKyNguonId(),c.catalogRevision(),c.phamVi(),hocKy==null?null:hocKy.getId());
        policy.kiemTraLuaChon(c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter());
        // Policy locking clears the shared persistence context; only copy immutable metadata here.
        if(hocKy!=null)hocKy=hocKyRepo.hocKy(hocKy.getId());
        var now=OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);UUID correlation=UUID.randomUUID();
        if(hocKy==null){
            hocKy=new HocKyHocBong();hocKy.setAcademicYear(term.academicYear());hocKy.setSemesterOrder(term.semesterOrder());
            hocKy.setStartDate(LocalDate.parse(term.startDate()));hocKy.setEndDate(term.endDate()==null?null:LocalDate.parse(term.endDate()));hocKy.setStatus("draft");hocKyRepo.persist(hocKy);
            ghiNhatKy(actor,"semester.initialized","hb_hoc_ky",hocKy.getId(),hocKy.getId(),null,DotXetMapper.hocKy(hocKy),correlation,now);
        }
        var anhXa=hocKyRepo.anhXaTheoNguon(c.hocKyNguonId()).orElse(null);
        if(anhXa==null){
            anhXa=new AnhXaHocKyNguon();anhXa.setSourceSystem("CTSV");anhXa.setSourceKind("ctsv_hoc_ky_id");anhXa.setSourceSemesterCode(""+c.hocKyNguonId());
            anhXa.setHocKyId(hocKy.getId());anhXa.setConfirmedBy(actor.userId());anhXa.setConfirmedAt(now);hocKyRepo.persist(anhXa);
            ghiNhatKy(actor,"semester.source-linked","hb_anh_xa_ky_nguon",anhXa.getId(),hocKy.getId(),null,Map.of("sourceSemesterId",""+c.hocKyNguonId(),"semesterId",hocKy.getId().toString()),correlation,now);
        }
        long period=hocKy.getId();var row=new DotXet();row.setHocKyId(period);row.setSourceMappingId(anhXa.getId());
        row.setNumber(number);row.setName(DauVaoDotXetValidator.name(hocKy.getAcademicYear(),hocKy.getSemesterOrder(),number));row.setStatus("draft");row.setCreatedBy(actor.userId());
        row.setMaLenhTao(key);row.setBamLenhTao(hash);repo.persist(row);
        long id=row.getId();byte[] tag=repo.khoaDotXet(id);var phienPhamVi=phamVi.themPhien(id,1,resolved,actor,now);
        repo.changeInputs(id,tag,phienPhamVi.getId(),c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter(),1);
        var after=truyVanDotXet.detail(id);ghiNhatKy(actor,"round.created","kkht_dot_xet",id,period,null,Map.of("round",after.body(),"scope",phamVi.version(phienPhamVi.getId())),correlation,now);
        return new DotXetDtos.Created(after,false);
    }
    public DotXetDtos.View capNhat(long id,DauVaoDotXetValidator.UpdateV3 c,String tag,HocBongAccess.Actor actor){
        khoaGhiDauVao();var before=truyVanDotXet.detail(id);HocBongEtagGuard.match(before.etag(),tag);
        var row=repo.dotXet(id);if(!"draft".equals(row.getStatus()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
        inputGuards.forEach(g->g.yeuCauDuocSua(id));
        long period=row.getHocKyId();int counter=row.getInputRevision();Long phamViCu=row.getPhamViHienTaiId();
        var previous=phamVi.version(phamViCu);byte[] bytes=repo.khoaDotXet(id);
        long sourceId=Long.parseLong(before.body().hocKyNguonId());
        var resolved=phamVi.xacDinhPhamVi(sourceId,c.catalogRevision(),c.phamVi(),period);
        policy.kiemTraLuaChon(c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter());
        boolean cungPhamVi=previous instanceof PhamViDtos.ProgramVersion p&&p.mode().equals(resolved.mode())
            &&p.catalogRevision().equals(resolved.catalogRevision())&&p.membershipRevision().equals(resolved.membershipRevision())&&p.groups().equals(resolved.groups());
        boolean cungCauHinh=before.body().phienQuyTacId()!=null&&before.body().phienQuyTacId().equals(""+c.phienQuyTacId())
            &&Objects.equals(before.body().applyGraduationEligibility(),c.applyGraduationEligibility())&&Objects.equals(before.body().programTypeFilter(),c.programTypeFilter());
        if(counter>0&&cungPhamVi&&cungCauHinh)return before;
        if(counter==Integer.MAX_VALUE||!cungPhamVi&&previous!=null&&previous.revision()==Integer.MAX_VALUE)throw new HocBongFailure(409,"ROUND_INPUT_REVISION_EXHAUSTED");
        var now=OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        long phamViId=cungPhamVi?phamViCu:phamVi.themPhien(id,previous==null?1:previous.revision()+1,resolved,actor,now).getId();
        repo.changeInputs(id,bytes,phamViId,c.phienQuyTacId(),c.applyGraduationEligibility(),c.programTypeFilter(),counter+1);
        var after=truyVanDotXet.detail(id);var duLieuCu=new LinkedHashMap<String,Object>();duLieuCu.put("round",before.body());duLieuCu.put("scope",previous);
        ghiNhatKy(actor,"round.inputs-updated","kkht_dot_xet",id,period,duLieuCu,Map.of("round",after.body(),"scope",phamVi.version(phamViId)),UUID.randomUUID(),now);
        return after;
    }
    private void khoaGhiDauVao(){
        if(policy==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        policy.khoaGhi();repo.khoaGhi();
    }
    private int soTiepTheo(long period){
        repo.lockPeriod(period);var existing=repo.cacDotTrongKy(period);
        for(var row:existing)if(row.getInputRevision()<1||row.getPhamViHienTaiId()==null||phamVi.formatVersion(row.getPhamViHienTaiId())!=3
            ||row.getPhienQuyTacId()==null||row.getApplyGraduationEligibility()==null||row.getProgramTypeFilter()==null)throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
        if(existing.isEmpty())return 1;var last=existing.getFirst();
        if(last.getNumber()==Integer.MAX_VALUE)throw new HocBongFailure(409,"ROUND_NUMBER_EXHAUSTED");
        var proof=completed.lanHoanTatMoiNhat(last.getId()).orElseThrow(()->new HocBongFailure(409,"ROUND_SEQUENCE_NOT_READY"));
        if(!proof.matches(last.getId(),last.getPhamViHienTaiId(),last.getInputRevision()))throw new HocBongFailure(409,"ROUND_SEQUENCE_NOT_READY");
        return last.getNumber()+1;
    }
    private void ghiNhatKy(HocBongAccess.Actor actor,String action,String type,long id,long period,Object before,Object after,UUID correlation,OffsetDateTime now){
        nhatKy.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),type,id,"semester:"+period,action,before,after,now,correlation));
    }

}
