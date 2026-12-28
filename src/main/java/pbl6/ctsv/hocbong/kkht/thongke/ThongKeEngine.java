package pbl6.ctsv.hocbong.kkht.thongke;

import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.service.TienHocBong;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

/** Pure aggregation of immutable facts, no SQL, live source or money rounding. */
public final class ThongKeEngine {
    public static Report aggregate(Filters q,Iterable<Data> data) {
        boolean found=q.roundId()==null;
        var selectedTerms=new HashSet<String>();
        var total=new Counter();var periods=new LinkedHashMap<String,PeriodBucket>();var reports=new ArrayList<RoundReport>();var groups=new ArrayList<GroupReport>();
        var seenRounds=new HashSet<String>();var ownership=new HashSet<String>();var people=new HashSet<String>();
        var groupIds=new HashSet<String>();var programmeIds=new HashSet<String>();long assessed=0,confirmed=0,published=0;
        for(var d:data){
            if(!ThongKeQuery.round(d.round(),q))continue;
            if(d.round().id().equals(q.roundId()))found=true;
            if(d.round().groups().stream().noneMatch(g->ThongKeQuery.group(g,q)))continue;
            selectedTerms.add(d.round().semester().id());
            var r=d.round();if(!seenRounds.add(r.id()))throw corrupt();
            if(r.assessed())assessed++;if(r.confirmed())confirmed++;if(r.published()){if(!r.confirmed())throw corrupt();published++;}
            for(var g:r.groups())if(ThongKeQuery.group(g,q)){groupIds.add(g.id());for(var p:g.programmes())if(q.programmeId()==null||q.programmeId().equals(p.id()))programmeIds.add(p.id());}
            if(!r.confirmed()){if(!d.funds().isEmpty()||!d.students().isEmpty())throw corrupt();reports.add(new RoundReport(r,null,null));continue;}
            if(!r.assessed())throw corrupt();
            var bucket=periods.computeIfAbsent(r.semester().id(),id->new PeriodBucket(r.semester()));var roundCount=new Counter();var roundMoney=new Money();
            var fundMap=new HashMap<Long,Fund>();var rowMap=new HashMap<Long,List<Student>>();
            for(var f:d.funds())if(fundMap.put(Long.parseLong(f.group().id()),f)!=null)throw corrupt();
            for(var s:d.students()){
                if(!fundMap.containsKey(s.groupId()))throw corrupt();rowMap.computeIfAbsent(s.groupId(),id->new ArrayList<>()).add(s);
            }
            for(var f:d.funds()){
                var g=f.group();if(!ThongKeQuery.group(g,q))continue;
                if(r.groups().stream().noneMatch(x->x.id().equals(g.id()))||!ownership.add(r.semester().id()+":"+g.id()))throw corrupt();
                var rows=rowMap.getOrDefault(Long.parseLong(g.id()),List.of());validate(f,rows);
                BigDecimal wholeGranted=rows.stream().filter(s->"CAP".equals(s.decision())).map(Student::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
                var money=financial(f.value(),wholeGranted);var count=new Counter();
                for(var s:rows){
                    if(!people.add(r.semester().id()+":"+s.studentId()))throw corrupt();
                    if(q.programmeId()!=null&&!q.programmeId().equals(Long.toString(s.programmeId())))continue;
                    count.add(s);roundCount.add(s);bucket.count.add(s);total.add(s);
                }
                roundMoney.add(money);bucket.money.add(money);groups.add(new GroupReport(r.semester(),r.id(),g,count.view(),money));
            }
            // A confirmed empty scope still has its saved group/fund, even with zero effective decisions.
            long expected=r.groups().stream().filter(g->ThongKeQuery.group(g,q)).count();
            if(d.funds().stream().filter(f->ThongKeQuery.group(f.group(),q)).count()!=expected)throw corrupt();
            reports.add(new RoundReport(r,roundCount.view(),roundMoney.view()));
        }
        if(!found)throw HocBongFailure.invalid("roundId");
        var periodReports=periods.values().stream().sorted(Comparator.comparing((PeriodBucket b)->b.semester.code()).thenComparing(b->b.semester.id()))
            .map(b->new PeriodReport(b.semester,b.count.view(),b.money.view())).toList();
        return new Report(q,new Progress(seenRounds.size(),assessed,confirmed,published,groupIds.size(),programmeIds.size()),total.view(),
            periodReports.size()==1&&selectedTerms.size()==1?periodReports.getFirst().funds():null,"WHOLE_GROUP",periodReports,reports,groups);
    }
    private static void validate(Fund f,List<Student> rows) {
        var expected=new HashSet<>(f.resultIds());var ids=new HashSet<Long>();var students=new HashSet<Long>();long yes=0,no=0,not=0;
        if(expected.size()!=f.resultIds().size()||rows.size()!=expected.size())throw corrupt();
        var programmes=new HashSet<Long>();f.group().programmes().forEach(p->programmes.add(Long.valueOf(p.id())));
        for(var s:rows){
            if(s.resultId()<1||s.studentId()<1||!ids.add(s.resultId())||!expected.contains(s.resultId())||!students.add(s.studentId())||!programmes.contains(s.programmeId()))throw corrupt();
            switch(s.status()){
                case "DAT"->{yes++;if(!Set.of("A","B","C").contains(s.level()==null?"":s.level())||!Set.of("CAP","KHONG_CAP").contains(s.decision()==null?"":s.decision())||s.amount()==null||s.amount().scale()>0&&s.amount().stripTrailingZeros().scale()>0||s.amount().signum()<0)throw corrupt();
                    if("KHONG_CAP".equals(s.decision())&&s.amount().signum()!=0)throw corrupt();}
                case "KHONG_DAT"->{no++;if(s.decision()!=null||s.amount()!=null)throw corrupt();}
                case "KHONG_XET"->{not++;if(s.decision()!=null||s.amount()!=null)throw corrupt();}
                default->throw corrupt();
            }
        }
        if(yes!=f.eligibleCount()||no!=f.failedCount()||not!=f.notAssessedCount())throw corrupt();
    }
    private static Funds financial(Funds f,BigDecimal granted) {
        if(decimal(f.openingBalance()).add(decimal(f.generatedFund())).compareTo(decimal(f.budget()))!=0)throw corrupt();
        return new Funds(f.openingBalance(),f.tuitionPaid(),f.generatedFund(),f.budget(),text(granted),text(decimal(f.budget()).subtract(granted)));
    }
    private static class Counter {
        final Set<Long> students=new HashSet<>(),recipients=new HashSet<>();long rows,yes,no,not,grants,notGranted,a,b,c;BigDecimal amount=BigDecimal.ZERO;
        void add(Student s){students.add(s.studentId());rows++;switch(s.status()){case "DAT"->yes++;case "KHONG_DAT"->no++;case "KHONG_XET"->not++;default->throw corrupt();}
            if("CAP".equals(s.decision())){recipients.add(s.studentId());grants++;amount=amount.add(s.amount());switch(s.level()){case "A"->a++;case "B"->b++;case "C"->c++;default->throw corrupt();}}
            if("KHONG_CAP".equals(s.decision()))notGranted++;
        }
        Counts view(){return new Counts(students.size(),rows,yes,no,not,recipients.size(),grants,notGranted,a,b,c,text(amount));}
    }
    private static class Money {
        BigDecimal opening=BigDecimal.ZERO,paid=BigDecimal.ZERO,generated=BigDecimal.ZERO,budget=BigDecimal.ZERO,granted=BigDecimal.ZERO,remaining=BigDecimal.ZERO;
        void add(Funds f){opening=opening.add(decimal(f.openingBalance()));paid=paid.add(decimal(f.tuitionPaid()));generated=generated.add(decimal(f.generatedFund()));budget=budget.add(decimal(f.budget()));granted=granted.add(decimal(f.grantedAmount()));remaining=remaining.add(decimal(f.remaining()));}
        Funds view(){return new Funds(text(opening),text(paid),text(generated),text(budget),text(granted),text(remaining));}
    }
    private static class PeriodBucket {
        final Semester semester;final Counter count=new Counter();final Money money=new Money();PeriodBucket(Semester s){semester=s;}
    }
    private static BigDecimal decimal(String s){try{return new BigDecimal(s);}catch(Exception e){throw corrupt();}}
    private static String text(BigDecimal n){return TienHocBong.canonical(n);}
    private static HocBongFailure corrupt(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
    private ThongKeEngine() {}
}
