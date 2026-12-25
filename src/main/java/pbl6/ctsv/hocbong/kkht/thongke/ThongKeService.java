package pbl6.ctsv.hocbong.kkht.thongke;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

/** Historical labels/funds, not current membership/source data. No writers or external calls. */
public final class ThongKeService {
    private final ThongKeRepository repo;private final HocKyHeThongService semesters;private final ObjectMapper json;
    public ThongKeService(ThongKeRepository repo,HocKyHeThongService semesters,ObjectMapper json){this.repo=repo;this.semesters=semesters;this.json=json;}
    private Map<Long,Semester> periods(){
        var values=new LinkedHashMap<Long,Semester>();for(long id:repo.semesterIds()){
            var s=semesters.doc(id);var period=MaHocKyValidator.period(s.code()).orElse(null);if(period==null||period.summer())continue;
            values.put(id,new Semester(s.id(),s.code(),s.name(),period.academicYear(),period.semesterOrder()));
        }return values;
    }
    private record Loaded(List<ThongKeRepository.Root> roots,List<Round> rounds) {}
    private Loaded load(String year,Map<Long,Semester> periods){
        return load(year,periods,null);
    }
    private Loaded load(String year,Map<Long,Semester> periods,Long roundId){
        var ids=periods.entrySet().stream().filter(e->e.getValue().academicYear().equals(year)).map(Map.Entry::getKey).toList();var roots=roundId==null?repo.rounds(ids):repo.rounds(ids,roundId);
        var scopes=repo.scopes(roots.stream().map(ThongKeRepository.Root::scopeId).distinct().toList());
        var rounds=roots.stream().map(r->{var groups=scopes.get(r.scopeId());if(groups==null||groups.isEmpty())throw corrupt();return new Round(""+r.id(),periods.get(r.semesterId()),r.number(),r.name(),r.assessed(),r.reviewId()!=null,r.published(),groups);}).toList();
        return new Loaded(roots,rounds);
    }
    public Catalogue catalogue(String year){
        var periods=periods();var years=periods.values().stream().map(Semester::academicYear).distinct().sorted(Comparator.reverseOrder()).toList();
        String selected=year==null?(years.isEmpty()?null:years.getFirst()):year;
        return new Catalogue(years,selected,selected==null?List.of():load(selected,periods).rounds());
    }
    public Report report(Filters q){
        var periods=periods();
        if(q.semesterId()!=null){var period=periods.get(Long.valueOf(q.semesterId()));if(period==null||!period.academicYear().equals(q.academicYear()))throw HocBongFailure.invalid("semesterId");}
        var scope=q.semesterId()==null?periods:Map.of(Long.valueOf(q.semesterId()),periods.get(Long.valueOf(q.semesterId())));
        var loaded=load(q.academicYear(),scope,q.roundId()==null?null:Long.valueOf(q.roundId()));var data=new ArrayList<Data>();int count=0;
        for(int i=0;i<loaded.roots().size();i++){
            var root=loaded.roots().get(i);var round=loaded.rounds().get(i);
            if(!ThongKeQuery.round(round,q))continue;
            if(round.groups().stream().noneMatch(g->ThongKeQuery.group(g,q))){data.add(new Data(round,List.of(),List.of()));continue;}
            if(!round.confirmed()){data.add(new Data(round,List.of(),List.of()));continue;}
            var run=repo.run(root.runId());var manifest=manifest(root,run);
            if(manifest.groups().stream().mapToLong(XepHangKetQua.Nhom::eligibleCount).sum()!=root.eligibleCount())throw corrupt();
            var funds=new ArrayList<Fund>();for(var g:manifest.groups()){
                var f=g.fund();var group=group(f.group());if(!ThongKeQuery.group(group,q))continue;
                funds.add(new Fund(group,f.versionId(),new Funds(f.openingBalance(),f.totalTuition(),f.generatedFund(),f.budget(),"0",f.budget()),g.resultIds(),g.eligibleCount(),g.failedCount(),g.notAssessedCount()));
            }
            var rows=new ArrayList<Student>();var groupIds=funds.stream().map(f->Long.valueOf(f.group().id())).toList();
            for(int start=0;start<groupIds.size();start+=200){var batch=repo.students(root.revisionId(),run.id(),run.generation(),groupIds.subList(start,Math.min(start+200,groupIds.size())),100000-count);count+=batch.size();if(count>100000)throw HocBongFailure.invalid("semesterId");rows.addAll(batch);}
            data.add(new Data(round,funds,rows));
        }
        return ThongKeEngine.aggregate(q,data);
    }
    private XepHangKetQua.Manifest manifest(ThongKeRepository.Root root,ThongKeRepository.Run run){try{
        if(run.roundId()!=root.id()||run.semesterId()!=root.semesterId()||run.scopeId()!=root.scopeId()||!Objects.equals(root.generation(),run.generation())||!Objects.equals(root.resultHash(),run.hash())||!HoanTatLanXetService.hoTroPhien(run.pipeline())||!"succeeded".equals(run.status())||run.publishedGeneration()==null||run.publishedGeneration()!=run.generation()||!run.completed())throw corrupt();
        var node=json.readTree(run.manifest());if(!HoanTatLanXetService.hash(json,node).equals(run.hash()))throw corrupt();return json.treeToValue(node,XepHangKetQua.Manifest.class);
    }catch(HocBongFailure e){throw e;}catch(Exception e){throw corrupt();}}
    private Group group(pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom g){return new Group(g.groupId(),g.groupName(),g.cohortId(),g.cohortCode(),g.facultyId(),g.facultyName(),g.programmes().stream().map(p->new Programme(p.id(),p.code(),p.name())).toList());}
    private static HocBongFailure corrupt(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}
