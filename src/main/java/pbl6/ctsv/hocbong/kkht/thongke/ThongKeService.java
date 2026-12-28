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
        var values=new LinkedHashMap<Long,Semester>();for(var entry:semesters.docNhieu(repo.semesterIds()).entrySet()){
            long id=entry.getKey();var s=entry.getValue();var period=MaHocKyValidator.period(s.code()).orElse(null);if(period==null||period.summer())continue;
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
    public Report report(Filters q){return report(q,scope(q));}
    public ReportPage page(Filters q,int page,ThongKeExcel.Order order,String expected){
        var loaded=scope(q);
        var stamp=HoanTatLanXetService.hash(json,List.of(q,loaded.roots()));
        if(expected!=null&&!stamp.equals(expected))throw new HocBongFailure(409,"VERSION_CONFLICT");
        var report=expected==null?report(q,loaded):null;
        var ranking=report==null?List.<Ranking>of():report.groups().stream()
            .map(g->new Ranking(g.roundId(),g.group().id(),g.counts().recipientCount(),g.counts().finalAmount())).toList();
        var selected=new ArrayList<ThongKeRepository.Selection>();
        for(int i=0;i<loaded.roots().size();i++){
            var round=loaded.rounds().get(i);var root=loaded.roots().get(i);
            if(!round.confirmed()||!ThongKeQuery.round(round,q))continue;
            for(var group:round.groups())if(ThongKeQuery.group(group,q))
                selected.add(new ThongKeRepository.Selection(root,round,group));
        }
        if(report!=null&&ranking.size()!=selected.size())throw corrupt();
        var rows=page==0&&order.column()==null&&report!=null?report.groups().stream().limit(20).toList()
            :repo.details(selected,q.programmeId(),page,order);
        if(rows.size()!=Math.min(20,Math.max(0,selected.size()-page*20)))throw corrupt();
        var summary=report==null?null:new Report(q,report.progress(),report.totals(),report.funds(),report.fundScope(),report.semesters(),report.rounds(),List.of());
        return new ReportPage(stamp,page,selected.size(),rows,summary,ranking);
    }
    private Loaded scope(Filters q){
        var periods=periods();
        if(q.semesterId()!=null){var period=periods.get(Long.valueOf(q.semesterId()));if(period==null||!period.academicYear().equals(q.academicYear()))throw HocBongFailure.invalid("semesterId");}
        var scope=q.semesterId()==null?periods:Map.of(Long.valueOf(q.semesterId()),periods.get(Long.valueOf(q.semesterId())));
        return load(q.academicYear(),scope,q.roundId()==null?null:Long.valueOf(q.roundId()));
    }
    private Report report(Filters q,Loaded loaded){
        return ThongKeEngine.aggregate(q,()->new Iterator<Data>(){
            int offset,remaining=100000;
            Iterator<Data> current=Collections.emptyIterator();
            public boolean hasNext(){
                while(!current.hasNext()&&offset<loaded.roots().size()){
                    int end=Math.min(offset+20,loaded.roots().size());
                    var batch=readBatch(loaded,q,offset,end,remaining);
                    for(var row:batch)remaining-=row.students().size();
                    current=batch.iterator();offset=end;
                }
                return current.hasNext();
            }
            public Data next(){if(!hasNext())throw new NoSuchElementException();return current.next();}
        });
    }
    private List<Data> readBatch(Loaded loaded,Filters q,int start,int end,int remaining){
        var ids=new ArrayList<Long>();
        for(int i=start;i<end;i++){
            var round=loaded.rounds().get(i);
            if(round.confirmed()&&ThongKeQuery.round(round,q)&&round.groups().stream().anyMatch(g->ThongKeQuery.group(g,q)))
                ids.add(loaded.roots().get(i).runId());
        }
        var runs=repo.runs(ids);var slices=new ArrayList<ThongKeRepository.Slice>();
        var byRound=new HashMap<Integer,List<Fund>>();
        for(int i=start;i<end;i++){
            var root=loaded.roots().get(i);var round=loaded.rounds().get(i);
            if(!round.confirmed()||!ThongKeQuery.round(round,q)||round.groups().stream().noneMatch(g->ThongKeQuery.group(g,q)))continue;
            var run=runs.remove(root.runId());if(run==null)throw corrupt();
            var manifest=manifest(root,run);
            if(manifest.groups().stream().mapToLong(XepHangKetQua.Nhom::eligibleCount).sum()!=root.eligibleCount())throw corrupt();
            var funds=new ArrayList<Fund>();for(var g:manifest.groups()){
                var f=g.fund();var group=group(f.group());if(!ThongKeQuery.group(group,q))continue;
                funds.add(new Fund(group,f.versionId(),new Funds(f.openingBalance(),f.totalTuition(),f.generatedFund(),f.budget(),"0",f.budget()),g.resultIds(),g.eligibleCount(),g.failedCount(),g.notAssessedCount()));
            }
            byRound.put(i,funds);
            for(var f:funds)slices.add(new ThongKeRepository.Slice(root.revisionId(),run.id(),run.generation(),Long.parseLong(f.group().id())));
        }
        var rows=new HashMap<Long,List<Student>>();
        for(int i=0;i<slices.size();i+=200){
            var batch=repo.students(slices.subList(i,Math.min(i+200,slices.size())),remaining);
            for(var e:batch.entrySet()){
                remaining-=e.getValue().size();if(remaining<0)throw HocBongFailure.invalid("semesterId");
                rows.computeIfAbsent(e.getKey(),x->new ArrayList<>()).addAll(e.getValue());
            }
        }
        var result=new ArrayList<Data>();
        for(int i=start;i<end;i++)result.add(new Data(loaded.rounds().get(i),byRound.getOrDefault(i,List.of()),
            rows.getOrDefault(loaded.roots().get(i).revisionId(),List.of())));
        return result;
    }
    private XepHangKetQua.Manifest manifest(ThongKeRepository.Root root,ThongKeRepository.Run run){try{
        if(run.roundId()!=root.id()||run.semesterId()!=root.semesterId()||run.scopeId()!=root.scopeId()||!Objects.equals(root.generation(),run.generation())||!Objects.equals(root.resultHash(),run.hash())||!HoanTatLanXetService.hoTroPhien(run.pipeline())||!"succeeded".equals(run.status())||run.publishedGeneration()==null||run.publishedGeneration()!=run.generation()||!run.completed())throw corrupt();
        var node=json.readTree(run.manifest());if(!HoanTatLanXetService.hash(json,node).equals(run.hash()))throw corrupt();return json.treeToValue(node,XepHangKetQua.Manifest.class);
    }catch(HocBongFailure e){throw e;}catch(Exception e){throw corrupt();}}
    private Group group(pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom g){return new Group(g.groupId(),g.groupName(),g.cohortId(),g.cohortCode(),g.facultyId(),g.facultyName(),g.programmes().stream().map(p->new Programme(p.id(),p.code(),p.name())).toList());}
    private static HocBongFailure corrupt(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}
