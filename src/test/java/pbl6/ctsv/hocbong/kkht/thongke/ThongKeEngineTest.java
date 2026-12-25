package pbl6.ctsv.hocbong.kkht.thongke;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static org.assertj.core.api.Assertions.*;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

class ThongKeEngineTest {
    final Semester s1=new Semester("21","2510","HKI","2025-2026",1),s2=new Semester("22","2520","HKII","2025-2026",2);
    final Group a=new Group("31","Nhóm A","41","K23","51","Khoa CNTT",List.of(new Programme("61","P1","CTĐT A"),new Programme("62","P2","CTĐT B")));
    final Group b=new Group("32","Nhóm B","41","K23","51","Khoa CNTT",List.of(new Programme("63","P3","CTĐT C")));
    final Filters all=new Filters("2025-2026",null,null,null,null,null,null);
    Student cap(long result,long student,long group,long programme,String amount){return new Student(result,student,group,programme,"DAT","A","CAP",new BigDecimal(amount));}
    Data fixture(Semester s,String round,Group g,List<Student> people){
        long yes=people.stream().filter(p->p.status().equals("DAT")).count(),no=people.stream().filter(p->p.status().equals("KHONG_DAT")).count();
        return new Data(new Round(round,s,1,"Đợt "+round,true,true,false,List.of(g)),List.of(new Fund(g,"71",new Funds("100","200","16","116","0","116"),people.stream().map(Student::resultId).toList(),(int)yes,(int)no,people.size()-(int)yes-(int)no)),people);
    }
    @Test void finalDecisionsAreDistinctFromAutomaticEligibilityAndRemainingCanBeNegative(){
        var input=fixture(s1,"1",a,List.of(cap(1,101,31,61,"200"),new Student(2,102,31,62,"DAT","B","KHONG_CAP",BigDecimal.ZERO),new Student(3,103,31,61,"KHONG_DAT",null,null,null),new Student(4,104,31,62,"KHONG_XET",null,null,null)));
        var r=ThongKeEngine.aggregate(all,List.of(input));assertThat(r.totals()).isEqualTo(new Counts(4,4,2,1,1,1,1,1,1,0,0,"200"));
        assertThat(r.funds().remaining()).isEqualTo("-84");assertThat(r.progress().confirmedRoundCount()).isEqualTo(1);
    }
    @Test void samePersonAcrossSemestersIsOnePersonAndTwoAwardsWithoutAddingCarryBalances(){
        var r=ThongKeEngine.aggregate(all,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,"100"))),fixture(s2,"2",a,List.of(cap(2,101,31,61,"80")))));
        assertThat(r.totals().studentCount()).isEqualTo(1);assertThat(r.totals().recipientCount()).isEqualTo(1);assertThat(r.totals().awardCount()).isEqualTo(2);
        assertThat(r.totals().assessmentCount()).isEqualTo(2);assertThat(r.totals().finalAmount()).isEqualTo("180");assertThat(r.funds()).isNull();assertThat(r.semesters()).hasSize(2);
    }
    @Test void programmeFilterChangesPeopleAndAwardsButFundAlwaysUsesWholeGroupDecisions(){
        var q=new Filters("2025-2026",null,null,null,null,null,"61");
        var r=ThongKeEngine.aggregate(q,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,"30"),cap(2,102,31,62,"40")))));
        assertThat(r.totals().finalAmount()).isEqualTo("30");assertThat(r.totals().studentCount()).isEqualTo(1);assertThat(r.funds().grantedAmount()).isEqualTo("70");
        assertThat(r.funds().remaining()).isEqualTo("46");assertThat(r.fundScope()).isEqualTo("WHOLE_GROUP");
    }
    @Test void draftRoundOnlyAffectsProgressNotOfficialMoneyOrCounts(){
        var draft=new Data(new Round("2",s1,2,"Đợt2",true,false,false,List.of(b)),List.of(),List.of());
        var r=ThongKeEngine.aggregate(all,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,"10"))),draft));
        assertThat(r.progress().roundCount()).isEqualTo(2);assertThat(r.progress().assessedRoundCount()).isEqualTo(2);assertThat(r.totals().finalAmount()).isEqualTo("10");
        assertThat(r.rounds().stream().filter(v->!v.round().confirmed()).findFirst().orElseThrow().counts()).isNull();
    }
    @Test void exactSumCanExceedSqlDecimal38AndJavascriptSafeInteger(){
        String big="99999999999999999999999999999999999999";
        var r=ThongKeEngine.aggregate(all,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,big),cap(2,102,31,62,big)))));
        assertThat(r.totals().finalAmount()).isEqualTo("199999999999999999999999999999999999998");
    }
    @Test void duplicateStudentInSameSemesterCannotBeHiddenByDistinctCounting(){
        assertThatThrownBy(()->ThongKeEngine.aggregate(all,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,"10"))),fixture(s1,"2",b,List.of(cap(2,101,32,63,"20")))))).isInstanceOf(HocBongFailure.class).hasMessage("RESULT_INTEGRITY_FAILED");
    }
    @Test void unknownOrMissingEffectiveDecisionFailsClosed(){
        var input=fixture(s1,"1",a,List.of(new Student(1,101,31,61,"DAT","A",null,null)));
        assertThatThrownBy(()->ThongKeEngine.aggregate(all,List.of(input))).hasMessage("RESULT_INTEGRITY_FAILED");
    }
    @Test void emptyConfirmedScopeStillHasFundsAndNoRecipients(){
        var r=ThongKeEngine.aggregate(all,List.of(fixture(s1,"1",a,List.of())));assertThat(r.totals().awardCount()).isZero();assertThat(r.funds().budget()).isEqualTo("116");
    }
    @Test void filtersKeepOnlyMatchingRoundSemesterFacultyCohortAndGroup(){
        var q=new Filters("2025-2026","21","1","41","51","31",null);
        var r=ThongKeEngine.aggregate(q,List.of(fixture(s1,"1",a,List.of(cap(1,101,31,61,"10"))),fixture(s2,"2",b,List.of(cap(2,102,32,63,"20")))));
        assertThat(r.progress().roundCount()).isEqualTo(1);assertThat(r.totals().finalAmount()).isEqualTo("10");assertThat(r.groups()).hasSize(1);
    }
}
