package pbl6.ctsv.hocbong.kkht.phamvi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import java.time.OffsetDateTime;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.DoiChieuHocKyService;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;

/** Draft catalogue and selection only. Never reads a student roster or academic/tuition facts. */
public final class PhamViFoundationService {
    public record DaChon(String mode,String catalogRevision,List<ScholarshipScopeSource.Program> programs){public DaChon{programs=List.copyOf(programs);}}
    private final ScholarshipScopeSource source;private final HocKyHeThongService hocKy;private final HocKyRepository legacy;
    private final DoiChieuHocKyService crosswalk;private final KetQuaXetHoanTatAccess completed;private final ObjectMapper json;private final PhamViRepository repo;
    public PhamViFoundationService(ScholarshipScopeSource source,HocKyHeThongService hocKy,HocKyRepository legacy,DoiChieuHocKyService crosswalk,KetQuaXetHoanTatAccess completed,ObjectMapper json,PhamViRepository repo){
        this.source=source;this.hocKy=hocKy;this.legacy=legacy;this.crosswalk=crosswalk;this.completed=completed;this.json=json;this.repo=repo;
    }
    public Long kyLegacy(long period){
        var alias=legacy.anhXaTheoNguon(period);if(alias.isEmpty()){
            var term=hocKy.doc(period);
            if(term.academicYear()!=null&&term.semesterOrder()!=null&&legacy.hocKyTheoNienKy(term.academicYear(),term.semesterOrder()).isPresent())throw new HocBongFailure(409,"SEMESTER_MAPPING_REQUIRED");
            return null;
        }
        var result=crosswalk.doiChieu(alias.get().getHocKyId());
        if(result.trangThai()!=DoiChieuHocKyService.TrangThai.KHOP)throw new HocBongFailure(409,"SEMESTER_MAPPING_CONFLICT");
        return result.hocKyHocBongId();
    }
    public ScholarshipScopeSource.ProgramCatalog khaDung(long period){
        return khaDung(period,null);
    }
    public ScholarshipScopeSource.ProgramCatalog khaDung(long period,Long currentRound){
        var term=hocKy.doc(period);if(!term.selectable())throw new HocBongFailure(409,term.unavailableReason());
        var catalogue=source.programCatalog(period);var assessed=new HashSet<>(completed.cacNhomDaXetHocKyFoundationNgoaiDot(period,currentRound));
        Long old=kyLegacy(period);if(old!=null)assessed.addAll(completed.cacNhomDaXet(old));
        var excluded=assessed.stream().map(KetQuaXetHoanTatAccess.GroupKey::programId).distinct().sorted().toList();
        var programs=catalogue.programs().stream().filter(p->!excluded.contains(p.programId())).sorted(Comparator.comparingLong(ScholarshipScopeSource.Program::nationalMajorId).thenComparingLong(ScholarshipScopeSource.Program::programId)).toList();
        try{String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of("hocbong:foundation-scope:1",catalogue.revision(),excluded))));
            return new ScholarshipScopeSource.ProgramCatalog(revision,programs);
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint draft catalogue",e);}
    }
    public DaChon xacDinh(long period,String revision,PhamViValidator.ProgramSelection selection){
        return xacDinh(period,revision,selection,null);
    }
    public DaChon xacDinh(long period,String revision,PhamViValidator.ProgramSelection selection,Long currentRound){
        var catalogue=khaDung(period,currentRound);if(!catalogue.revision().equals(revision))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var index=new HashMap<PhamViValidator.ProgramKey,ScholarshipScopeSource.Program>();
        catalogue.programs().forEach(p->{if(index.put(new PhamViValidator.ProgramKey(p.nationalMajorId(),p.programId()),p)!=null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");});
        var programs="all".equals(selection.mode())?catalogue.programs():selection.groups().stream().map(k->{var p=index.get(k);if(p==null)throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");return p;}).toList();
        if(programs.isEmpty())throw new HocBongFailure(409,"SCOPE_EMPTY");if(programs.size()>PhamViValidator.LIMIT)throw HocBongFailure.invalid("scope");
        return new DaChon(selection.mode(),revision,programs);
    }
    public PhamViDtos.Catalog catalog(long period,Long major,Long program,String text,int[] page){
        return catalog(period,major,program,text,page,null);
    }
    public PhamViDtos.Catalog catalog(long period,Long major,Long program,String text,int[] page,Long currentRound){
        var catalogue=khaDung(period,currentRound);String q=text==null?null:text.toLowerCase(Locale.ROOT);
        var values=catalogue.programs().stream().filter(p->major==null||p.nationalMajorId()==major).filter(p->program==null||p.programId()==program)
            .filter(p->q==null||contains(p.nationalMajorCode(),q)||contains(p.nationalMajorName(),q)||contains(p.programCode(),q)||contains(p.programName(),q))
            .sorted(Comparator.comparing(ScholarshipScopeSource.Program::nationalMajorCode,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(ScholarshipScopeSource.Program::programCode,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingLong(ScholarshipScopeSource.Program::programId)).toList();
        int start=Math.min(values.size(),page[0]*page[1]);return new PhamViDtos.Catalog(4,catalogue.revision(),values.subList(start,Math.min(values.size(),start+page[1])).stream().map(p->new PhamViDtos.Programme(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode())).toList(),page[0],page[1],values.size());
    }
    private static boolean contains(String value,String text){return value!=null&&value.toLowerCase(Locale.ROOT).contains(text);}
    public List<DotXetFoundationDtos.Nhom> nhom(DaChon selected){return selected.programs().stream().map(p->new DotXetFoundationDtos.Nhom(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode(),null)).toList();}
    public long luu(long round,int revision,DaChon selected,HocBongAccess.Actor actor,OffsetDateTime now){
        var header=new PhienPhamViDotXet();header.setFormatVersion((byte)4);header.setDotXetId(round);header.setRevision(revision);header.setMode(selected.mode());header.setCatalogRevision(selected.catalogRevision());header.setCreatedBy(actor.userId());header.setCreatedAt(now);repo.persist(header);
        for(var p:selected.programs()){
            var row=new NhomPhamVi();row.setFormatVersion((byte)4);row.setPhamViId(header.getId());row.setNationalMajorId(p.nationalMajorId());row.setProgramId(p.programId());row.setMajorCode(p.nationalMajorCode());row.setMajorName(p.nationalMajorName());row.setProgramCode(p.programCode());row.setProgramName(p.programName());row.setProgramType(p.programType());row.setProgramStartSemesterId(p.startSemesterId());row.setProgramStartSemesterCode(p.startSemesterCode());repo.persist(row);
        }
        return header.getId();
    }
    public DotXetFoundationDtos.PhamVi doc(long id){
        var header=repo.phamVi(id);if(header.getFormatVersion()!=4)throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        var groups=repo.cacNhomPhamVi(id).stream().map(p->new DotXetFoundationDtos.Nhom(""+p.getNationalMajorId(),p.getMajorCode(),p.getMajorName(),""+p.getProgramId(),p.getProgramCode(),p.getProgramName(),p.getProgramType(),""+p.getProgramStartSemesterId(),p.getProgramStartSemesterCode(),null)).toList();
        return new DotXetFoundationDtos.PhamVi(4,""+id,header.getRevision(),header.getMode(),header.getCatalogRevision(),null,groups);
    }
}
