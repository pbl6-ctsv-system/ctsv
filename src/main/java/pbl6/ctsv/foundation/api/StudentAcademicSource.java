package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Read-only academic data for a date, in the caller TX. Reference keys belong to the caller.
 * Values are the current synchronized source for that semester, not a historical score snapshot. */
public interface StudentAcademicSource {
    record AtDate(long reference,long studentId,LocalDate date) {}
    record Scores(long reference,LocalDate referenceDate,Long semesterId,String semesterName,String academicYear,
                  BigDecimal average,BigDecimal conduct,String status) {}
    enum Metric { AVERAGE, CONDUCT }
    enum Direction { ASC, DESC }
    List<Scores> read(List<AtDate> requests);
    /** Sort the entire authorized candidate set before paging; NULL last in both directions. */
    List<Scores> pageByScore(List<AtDate> requests,Metric metric,Direction direction,int page,int size);
}
