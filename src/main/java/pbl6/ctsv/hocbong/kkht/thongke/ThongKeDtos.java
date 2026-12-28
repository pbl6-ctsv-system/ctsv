package pbl6.ctsv.hocbong.kkht.thongke;

import java.math.BigDecimal;
import java.util.List;

public final class ThongKeDtos {
    public static final String MEDIA="application/vnd.ctsv.hocbong.statistics-1+json";
    public record Semester(String id,String code,String name,String academicYear,int order) {}
    public record Programme(String id,String code,String name) {}
    public record Group(String id,String name,String cohortId,String cohortCode,String facultyId,String facultyName,List<Programme> programmes) {
        public Group {programmes=List.copyOf(programmes);}
    }
    public record Round(String id,Semester semester,int number,String name,boolean assessed,boolean confirmed,boolean published,List<Group> groups) {
        public Round {groups=List.copyOf(groups);}
    }
    public record Catalogue(List<String> academicYears,String academicYear,List<Round> rounds) {public Catalogue {academicYears=List.copyOf(academicYears);rounds=List.copyOf(rounds);}}
    public record Filters(String academicYear,String semesterId,String roundId,String cohortId,String facultyId,String groupId,String programmeId) {}
    public record Counts(long studentCount,long assessmentCount,long eligibleCount,long failedCount,long notAssessedCount,
                         long recipientCount,long awardCount,long notGrantedCount,long levelA,long levelB,long levelC,String finalAmount) {}
    public record Funds(String openingBalance,String tuitionPaid,String generatedFund,String budget,String grantedAmount,String remaining) {}
    public record Progress(long roundCount,long assessedRoundCount,long confirmedRoundCount,long publishedRoundCount,long groupCount,long programmeCount) {}
    public record PeriodReport(Semester semester,Counts counts,Funds funds) {}
    public record RoundReport(Round round,Counts counts,Funds funds) {}
    public record GroupReport(Semester semester,String roundId,Group group,Counts counts,Funds funds) {}
    public record Report(Filters filters,Progress progress,Counts totals,Funds funds,String fundScope,
                         List<PeriodReport> semesters,List<RoundReport> rounds,List<GroupReport> groups) {
        public Report {semesters=List.copyOf(semesters);rounds=List.copyOf(rounds);groups=List.copyOf(groups);}
    }
    // Internal detached facts. Never serialize student IDs into report DTOs.
    public record Ranking(String roundId,String groupId,long recipientCount,String finalAmount){}
    public record ReportPage(String revision,int page,int total,List<GroupReport> items,Report report,List<Ranking> ranking){}
    public record Student(long resultId,long studentId,long groupId,long programmeId,String status,String level,String decision,BigDecimal amount) {}
    public record Fund(Group group,String versionId,Funds value,List<Long> resultIds,int eligibleCount,int failedCount,int notAssessedCount) {
        public Fund {resultIds=List.copyOf(resultIds);}
    }
    public record Data(Round round,List<Fund> funds,List<Student> students) {
        public Data {funds=List.copyOf(funds);students=List.copyOf(students);}
    }
    private ThongKeDtos() {}
}
