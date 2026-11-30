package pbl6.ctsv.hocbong.kkht.phamvi.service;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.kkht.phamvi.mapper.PhamViMapper;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;import java.util.*;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
/** Catalogue/selected roster/append-only snapshots in caller transaction. No root writer dependency. */
public class PhamViService {
    private final PhamViRepository repo;private final HocKyService hocKy;private final ScholarshipScopeSource source;private final KetQuaXetHoanTatAccess completed;private final ObjectMapper json;
    public PhamViService(PhamViRepository repo,HocKyService hocKy,ScholarshipScopeSource source,KetQuaXetHoanTatAccess completed,ObjectMapper json){this.repo=repo;this.hocKy=hocKy;this.source=source;this.completed=completed;this.json=json;}
    public record ResolvedV3(String mode,String catalogRevision,String membershipRevision,List<PhamViDtos.ProgramGroup> groups) {
        public ResolvedV3 {groups=List.copyOf(groups);}
    }
    public PhamViDtos.Catalog catalog(long sourceId,Long major,Long program,String q,int[] page) {
        var hocKyNguon=hocKy.yeuCauHocKyKhaDung(sourceId);
        var catalog=eligible(sourceId,hocKyNguon.hocKyHocBongId()==null?null:Long.parseLong(hocKyNguon.hocKyHocBongId()));
        var text=q==null?null:q.toLowerCase(Locale.ROOT);
        var groups=catalog.programs().stream().filter(g->major==null||g.nationalMajorId()==major)
            .filter(g->program==null||g.programId()==program)
            .filter(g->text==null||contains(g.nationalMajorCode(),text)||contains(g.nationalMajorName(),text)||contains(g.programCode(),text)||contains(g.programName(),text))
            .sorted(DISPLAY).toList();
        int from=Math.min(groups.size(),page[0]*page[1]);
        return new PhamViDtos.Catalog(3,catalog.revision(),groups.subList(from,Math.min(groups.size(),from+page[1])).stream().map(PhamViService::dto).toList(),page[0],page[1],groups.size());
    }
    private ScholarshipScopeSource.ProgramCatalog eligible(long sourceId,Long period) {
        var catalog=source.programCatalog(sourceId);
        var assessed=period==null?Set.<KetQuaXetHoanTatAccess.GroupKey>of():completed.cacNhomDaXet(period);
        var excluded=assessed.stream().map(KetQuaXetHoanTatAccess.GroupKey::programId).sorted().distinct().toList();
        var programs=catalog.programs().stream().filter(p->!excluded.contains(p.programId())).toList();
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            var revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(List.of("hocbong:programme-eligibility:v3",catalog.revision(),excluded))));
            return new ScholarshipScopeSource.ProgramCatalog(revision,programs);
        } catch(Exception e) {throw new IllegalStateException("Cannot fingerprint programme eligibility",e);}
    }
    public ResolvedV3 xacDinhPhamVi(long sourceId,String revision,PhamViValidator.ProgramSelection selection,Long period) {
        hocKy.yeuCauHocKyKhaDung(sourceId);var catalog=eligible(sourceId,period);
        if(!catalog.revision().equals(revision)) throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var available=new HashMap<PhamViValidator.ProgramKey,ScholarshipScopeSource.Program>();
        catalog.programs().forEach(p->available.put(new PhamViValidator.ProgramKey(p.nationalMajorId(),p.programId()),p));
        List<ScholarshipScopeSource.Program> programs;
        if("all".equals(selection.mode())) {
            if(available.isEmpty()) throw new HocBongFailure(409,"SCOPE_EMPTY");
            if(available.size()>PhamViValidator.LIMIT) throw HocBongFailure.invalid("scope");
            programs=available.values().stream().sorted(IDS).toList();
        } else programs=selection.groups().stream().map(key->{var p=available.get(key);if(p==null)throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");return p;}).toList();
        var roster=source.programRoster(sourceId,programs.stream().map(ScholarshipScopeSource.Program::programId).toList());
        var counts=new HashMap<Long,Integer>();
        for(var count:roster.counts()) if(count.studentCount()<0||counts.put(count.programId(),count.studentCount())!=null)
            throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
        if(!counts.keySet().equals(new HashSet<>(programs.stream().map(ScholarshipScopeSource.Program::programId).toList())))
            throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
        if(counts.values().stream().mapToLong(Integer::longValue).sum()==0) throw new HocBongFailure(409,"SCOPE_EMPTY");
        var groups=programs.stream().map(p->{
            Integer count=counts.get(p.programId());if(count==null||count<0)throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
            return new PhamViDtos.ProgramGroup(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode(),count);
        }).toList();
        return new ResolvedV3(selection.mode(),revision,roster.revision(),groups);
    }
    public PhienPhamViDotXet themPhien(long dotXet,int revision,ResolvedV3 resolved,HocBongAccess.Actor actor,OffsetDateTime now) {
        var phamVi=new PhienPhamViDotXet();phamVi.setFormatVersion((byte)3);phamVi.setDotXetId(dotXet);phamVi.setRevision(revision);phamVi.setMode(resolved.mode());
        phamVi.setCatalogRevision(resolved.catalogRevision());phamVi.setMembershipRevision(resolved.membershipRevision());phamVi.setCreatedBy(actor.userId());phamVi.setCreatedAt(now);repo.persist(phamVi);
        for(var value:resolved.groups()) {
            var group=new NhomPhamVi();group.setFormatVersion((byte)3);group.setPhamViId(phamVi.getId());
            group.setNationalMajorId(Long.parseLong(value.nationalMajorId()));group.setProgramId(Long.parseLong(value.programId()));
            group.setMajorCode(value.nationalMajorCode());group.setMajorName(value.nationalMajorName());group.setProgramCode(value.programCode());group.setProgramName(value.programName());
            group.setProgramType(value.programType());group.setProgramStartSemesterId(Long.parseLong(value.startSemesterId()));group.setProgramStartSemesterCode(value.startSemesterCode());group.setStudentCount(value.studentCount());repo.persist(group);
        }
        return phamVi;
    }
    private static PhamViDtos.Programme dto(ScholarshipScopeSource.Program p) {
        return new PhamViDtos.Programme(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode());
    }
    private static boolean contains(String value,String text) {return value!=null&&value.toLowerCase(Locale.ROOT).contains(text);}
    public PhamViDtos.PhamViDaLuu version(Long id){if(id==null)return null;return PhamViMapper.version(repo.phamVi(id),repo.cacNhomPhamVi(id));}
    public byte formatVersion(long id){return repo.phamVi(id).getFormatVersion();}
    private static final Comparator<ScholarshipScopeSource.Program> IDS=Comparator.comparingLong(ScholarshipScopeSource.Program::nationalMajorId).thenComparingLong(ScholarshipScopeSource.Program::programId);
    private static final Comparator<ScholarshipScopeSource.Program> DISPLAY=Comparator.comparing(ScholarshipScopeSource.Program::nationalMajorCode,Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(ScholarshipScopeSource.Program::programCode,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(IDS);
}
