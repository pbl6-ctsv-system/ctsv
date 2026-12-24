package pbl6.ctsv.hocbong.kkht.cauhinh.quy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.NguCanhNhomDotXetAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper.tien;

/** Caller HocBongAccess owns one local transaction, including locks, source reads, CAS publication and audit. */
public final class QuyService {
    private static final String FINANCIAL_POLICY="VALID_STUDENTS_ONLY_V1";
    private final QuyRepository repo;private final DotXetNhomService rounds;private final NguCanhNhomDotXetAccess contexts;
    private final PhamViNhomService catalogue;private final HocVuHocBongTheoKySource facts;
    private final ObjectMapper json;private final QuyMapper mapper;private final NhatKyHocBongWriter audit;private final Clock clock;
    private final List<DauVaoDotXetGuard> guards;
    public QuyService(QuyRepository repo,DotXetNhomService rounds,NguCanhNhomDotXetAccess contexts,PhamViNhomService catalogue,
            HocVuHocBongTheoKySource facts,ObjectMapper json,NhatKyHocBongWriter audit,Clock clock,List<DauVaoDotXetGuard> guards){
        this.repo=repo;this.rounds=rounds;this.contexts=contexts;this.catalogue=catalogue;this.facts=facts;this.json=json;this.mapper=new QuyMapper(json);this.audit=audit;this.clock=clock;
        this.guards=List.copyOf(guards);
    }
    public DanhSach danhSach(long round){
        tx();var view=rounds.doc(round);var r=grouped(view);long term=Long.parseLong(r.semester().id());var values=new ArrayList<ChiTietNhom>();
        for(var g:r.scope().groups().stream().sorted(Comparator.comparingLong((Nhom g)->Long.parseLong(g.cohortId())).thenComparingLong(g->Long.parseLong(g.groupId()))).toList()){
            var root=repo.khoa(term,Long.parseLong(g.cohortId()),Long.parseLong(g.groupId()),false);
            values.add(new ChiTietNhom(g,mapper.quy(term,Long.parseLong(g.cohortId()),Long.parseLong(g.groupId()),root,current(root)),tag(term,g,root)));
        }
        return new DanhSach(view.etag(),""+term,values);
    }
    public XemTruoc xemTruoc(long round,long cohort,long major,String roundTag){return preview(chuanBi(round,cohort,major,roundTag,null,false));}
    /** Run enqueue already acquired every fund lock and streamed validated financial rows through the public source. */
    public void kiemTraNguonChoLanXet(long round,List<CanCuQuyValidator.Dong> financial){
        kiemTraNguonChoLanXet(round,financial,List.of());
    }
    public void kiemTraNguonChoLanXet(long round,List<CanCuQuyValidator.Dong> financial,List<CanCuQuyValidator.BoQua> exclusions){
        kiemTraNguonChoLanXet(round,financial,exclusions,null,null);
    }
    public void kiemTraNguonChoLanXetNhom(long round,long cohort,long group,List<CanCuQuyValidator.Dong> financial,List<CanCuQuyValidator.BoQua> exclusions){
        kiemTraNguonChoLanXet(round,financial,exclusions,cohort,group);
    }
    private void kiemTraNguonChoLanXet(long round,List<CanCuQuyValidator.Dong> financial,List<CanCuQuyValidator.BoQua> exclusions,Long cohort,Long selectedGroup){
        var saved=danhSach(round);long term=Long.parseLong(saved.semesterId());
        boolean found=false;
        for(var item:saved.groups()){
            var g=item.group();if(selectedGroup!=null&&(!g.cohortId().equals(cohort.toString())||!g.groupId().equals(selectedGroup.toString())))continue;found=true;
            var programmes=ids(g);var root=repo.khoa(term,Long.parseLong(g.cohortId()),Long.parseLong(g.groupId()),false);
            var version=current(root);if(root==null||root.getSoDuKyTruoc()==null||version==null)throw new HocBongFailure(409,"FUND_DATA_NOT_READY");
            var groupStudents=financial.stream().filter(r->programmes.contains(r.programmeId())).map(r->Long.toString(r.studentId())).collect(java.util.stream.Collectors.toSet());
            var skipped=exclusions.stream().filter(r->groupStudents.contains(r.studentId())).sorted(Comparator.comparingLong(r->Long.parseLong(r.studentId()))).toList();
            var skippedIds=skipped.stream().map(CanCuQuyValidator.BoQua::studentId).collect(java.util.stream.Collectors.toSet());
            var rows=financial.stream().filter(r->programmes.contains(r.programmeId())&&!skippedIds.contains(Long.toString(r.studentId()))).sorted(Comparator.comparingLong(CanCuQuyValidator.Dong::studentId)).toList();
            var total=rows.stream().map(CanCuQuyValidator.Dong::amount).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add);
            var money=TinhTienQuy.tinh(total,root.getSoDuKyTruoc());var basis=canCu(term,g,root,money,programmes);
            boolean selective=selective(version);
            // FULL-4 reuses the exact saved contribution policy; missing tuition never removes eligibility.
            if(selective)addPolicy(basis,skipped);
            if(!version.getPhienNguon().equals(financialHash(basis,rows,selective)))throw new HocBongFailure(409,"FUND_DATA_NOT_READY");
        }
        if(selectedGroup!=null&&!found)throw new HocBongFailure(409,"FUND_DATA_NOT_READY");
    }
    public DaLuu luu(long round,long cohort,long major,String roundTag,String fundTag,String previewRevision,HocBongAccess.Actor actor){
        // Context acquires global round fence before this shared-fund guard reads active reservations.
        var ctx=contexts.yeuCauHienHanh(round,roundTag);
        guards.forEach(g->g.yeuCauDuocSuaQuy(Long.parseLong(ctx.dotXet().semester().id()),cohort,major));
        var p=chuanBi(round,cohort,major,roundTag,fundTag,true);var before=current(p.root());
        if(!p.previewRevision().equals(previewRevision))throw new HocBongFailure(409,"FUND_SOURCE_CHANGED");
        if(before!=null&&before.getPhienNguon().equals(p.sourceRevision()))return result(p,false);
        var correlation=UUID.randomUUID();var now=OffsetDateTime.now(clock);
        var version=new PhienQuy(p.root(),before,p.checked().rows().size(),p.money(),p.sourceRevision(),p.basis(),actor.userId(),now,correlation);
        repo.them(version);
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_nhom_quy",p.root().getId(),"foundation-semester:"+p.semester(),"fund.version-created",
            before==null?null:mapper.phien(before),mapper.phien(version),now,correlation));
        var root=repo.khoa(p.semester(),cohort,major,true);
        return new DaLuu(mapper.quy(p.semester(),cohort,major,root,current(root)),tag(p.semester(),p.group(),root),true);
    }
    public LichSu lichSu(long round,long cohort,long major,int[] page){
        var root=readRoot(round,cohort,major);
        return root==null?new LichSu(List.of(),page[0],page[1],0):new LichSu(repo.lichSu(root.getId(),page).stream().map(mapper::phien).toList(),page[0],page[1],repo.dem(root.getId()));
    }
    public View phien(long round,long cohort,long major,long id){
        var root=readRoot(round,cohort,major);if(root==null)throw new HocBongFailure(404,"NOT_FOUND");
        var value=mapper.phien(repo.phien(root.getId(),id));return new View(value,"\""+hash(List.of("hocbong:fund-version:1",value))+"\"");
    }
    private NhomQuy readRoot(long round,long cohort,long major){
        tx();var r=grouped(rounds.doc(round));group(r.scope().groups(),cohort,major);
        return repo.khoa(Long.parseLong(r.semester().id()),cohort,major,false);
    }
    private record Preparation(long semester,Nhom group,String roundTag,NhomQuy root,String fundTag,CanCuQuyValidator.KetQua checked,
            TinhTienQuy.KetQua money,String sourceRevision,String previewRevision,String basis){}
    private Preparation chuanBi(long round,long cohort,long major,String roundTag,String fundTag,boolean write){
        tx();var ctx=contexts.yeuCauHienHanh(round,roundTag);var g=group(ctx.phamVi().groups(),cohort,major);long semester=Long.parseLong(ctx.dotXet().semester().id());
        if(g.membershipChanged()||g.deleted())throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var root=repo.khoa(semester,cohort,major,write);var actual=tag(semester,g,root);if(write)HocBongEtagGuard.match(actual,fundTag);
        if(root==null||root.getSoDuKyTruoc()==null)throw new HocBongFailure(409,"FUND_BALANCE_MISSING");
        var now=catalogue.khaDung(semester,round).items().stream().filter(i->i.group().cohortId().equals(g.cohortId())&&i.group().groupId().equals(g.groupId())).findFirst();
        if(now.isEmpty()||!now.get().selectable()||!Objects.equals(now.get().group().facultyId(),g.facultyId())
                ||!Objects.equals(now.get().group().nationalMajorId(),g.nationalMajorId())||!ids(g).equals(ids(now.get().group())))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var programmes=ids(g);var data=facts.doc(semester,programmes.stream().sorted().toList());
        if(data==null||data.hocKyId()!=semester)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var checked=new CanCuQuyValidator().kiemTraChoQuy(data,programmes);var money=TinhTienQuy.tinh(checked.total(),root.getSoDuKyTruoc());
        var basis=canCu(semester,g,root,money,programmes);
        addPolicy(basis,checked.excludedStudents());
        String source=financialHash(basis,checked.rows(),true);basis.put("financialRevision",source);
        String preview=hash(List.of("hocbong:fund-preview:2",round,roundTag,actual,source,data.phienDuLieu()));
        return new Preparation(semester,g,roundTag,root,actual,checked,money,source,preview,encode(basis));
    }
    private LinkedHashMap<String,Object> canCu(long semester,Nhom g,NhomQuy root,TinhTienQuy.KetQua money,Set<Long> programmes){
        var basis=new LinkedHashMap<String,Object>();basis.put("formatVersion",2);basis.put("semesterId",""+semester);basis.put("cohortId",g.cohortId());basis.put("groupId",g.groupId());basis.put("membershipRevision",g.membershipRevision());basis.put("group",g);
        basis.put("programmeIds",programmes.stream().sorted().map(String::valueOf).toList());basis.put("openingBalanceRootId",root.getId().toString());basis.put("openingBalance",tien(money.opening()));
        basis.put("openingBalanceBasis",root.getCanCuSoDu());basis.put("rate","0.08");basis.put("rounding","NONE");return basis;
    }
    private static void addPolicy(LinkedHashMap<String,Object> basis,List<CanCuQuyValidator.BoQua> skipped){basis.put("financialPolicy",FINANCIAL_POLICY);basis.put("excludedStudents",skipped);}
    private String financialHash(LinkedHashMap<String,Object> basis,List<CanCuQuyValidator.Dong> rows,boolean selective){return hash(Arrays.asList(selective?"hocbong:fund-source:2":"hocbong:fund-source:1",basis,rows));}
    private boolean selective(PhienQuy version){try{
        var basis=json.readTree(version.getCanCuJson());if(!basis.has("financialPolicy"))return false;
        if(!FINANCIAL_POLICY.equals(basis.path("financialPolicy").asText())||!basis.path("excludedStudents").isArray())throw new HocBongFailure(409,"FUND_DATA_NOT_READY");return true;
    }catch(java.io.IOException e){throw new HocBongFailure(409,"FUND_DATA_NOT_READY");}}
    private XemTruoc preview(Preparation p){
        var saved=current(p.root());boolean required=saved==null||!saved.getPhienNguon().equals(p.sourceRevision());
        return new XemTruoc(p.group(),p.fundTag(),p.roundTag(),p.previewRevision(),p.checked().rows().size(),tien(p.money().total()),tien(p.money().opening()),tien(p.money().generated()),tien(p.money().budget()),saved==null?null:saved.getId().toString(),p.checked().excludedStudents(),required);
    }
    private DaLuu result(Preparation p,boolean changed){return new DaLuu(mapper.quy(p.semester(),Long.parseLong(p.group().cohortId()),Long.parseLong(p.group().groupId()),p.root(),current(p.root())),p.fundTag(),changed);}
    private PhienQuy current(NhomQuy root){return root==null||root.getPhienHienTaiId()==null?null:repo.phien(root.getId(),root.getPhienHienTaiId());}
    private String tag(long term,Nhom group,NhomQuy root){return QuyMapper.etag(json,term,group.cohortId(),group.groupId(),root);}
    private String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException("Cannot fingerprint fund",e);}}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot encode fund basis",e);}}
    private static Nhom group(List<Nhom> values,long cohort,long major){return values.stream().filter(g->g.cohortId().equals(""+cohort)&&g.groupId().equals(""+major)).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
    private static Set<Long> ids(Nhom group){return group.programmes().stream().map(p->Long.valueOf(p.id())).collect(java.util.stream.Collectors.toCollection(TreeSet::new));}
    private static DotXetNhomDtos.DotXet grouped(DotXetNhomDtos.View view){if(view.body() instanceof DotXetNhomDtos.DotXet r)return r;throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");}
    private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Fund requires caller transaction");}
}
