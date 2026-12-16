package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class TuitionAggregationTest {
    private final ObjectMapper json = new ObjectMapper();

    private com.fasterxml.jackson.databind.JsonNode line(String student, String period, String amount, boolean paid) {
        var data = json.createObjectNode().put("student_source_id", student)
                .put("plan_source_id", period).put("student_record_code", "HS" + student)
                .put("semester_code", period);
        if (amount == null) data.putNull(paid ? "paid_amount" : "due_amount");
        else data.put(paid ? "paid_amount" : "due_amount", amount);
        return data;
    }

    @Test void sumsBothSidesIndependentlyAfterMergingSummer() {
        var totals = new TuitionAggregation();
        totals.add(line("1", "2520", "10.125", true), true);
        totals.add(line("1", "2520", "2", true), true);
        totals.add(line("1", "2521", "-1.005", true), true);
        totals.add(line("1", "2520", "20", false), false);
        totals.add(line("1", "2521", "3.5", false), false);
        totals.add(line("1", "2521", null, false), false);
        var row = totals.rows().getFirst();
        assertThat(totals.rows()).hasSize(1);
        assertThat(row.semesterCode()).isEqualTo("2520");
        assertThat(row.paid()).isEqualByComparingTo("11.120");
        assertThat(row.due()).isEqualByComparingTo("23.5");
        assertThat(row.paidLines()).isEqualTo(3);
        assertThat(row.dueLines()).isEqualTo(3);
    }

    @Test void keepsStudentsYearsAndFirstSemesterSeparate() {
        var totals = new TuitionAggregation();
        for (String period : new String[]{"2510", "2520", "2621"}) totals.add(line("1", period, "1", true), true);
        totals.add(line("2", "2520", "1", true), true);
        assertThat(totals.rows()).hasSize(4);
    }

    @Test void distinguishesAbsentSideFromPresentNullDue() {
        var totals = new TuitionAggregation();
        totals.add(line("1", "2521", null, false), false);
        var row = totals.rows().getFirst();
        assertThat(row.paid()).isNull();
        assertThat(row.due()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(row.paidLines()).isZero();
    }
    @Test void zeroFillsMissingTuitionSidesAndKeepsEntireNegativeDueGroup() {
        var totals=new TuitionAggregation();
        totals.add(line("1","2520","5",true),true);
        totals.add(line("2","2521","7",false),false);
        totals.add(line("3","2520","10",false),false);
        totals.add(line("3","2521","-11",false),false);
        totals.add(line("3","2521","100",true),true);
        assertThat(totals.rows()).hasSize(3);
        var accepted=totals.acceptedRows();
        assertThat(accepted).hasSize(3);
        assertThat(accepted.getFirst().paid()).isEqualByComparingTo("5");
        assertThat(accepted.getFirst().due()).isZero();
        assertThat(accepted.get(1).paid()).isZero();
        assertThat(accepted.get(1).due()).isEqualByComparingTo("7");
        assertThat(accepted.getLast().paid()).isEqualByComparingTo("100");
        assertThat(accepted.getLast().due()).isEqualByComparingTo("-1");
    }
    @Test void nullRawAmountsOnBothSidesBecomeZeroWithoutDroppingTheGroup() {
        var totals=new TuitionAggregation();
        totals.add(line("1","2520",null,true),true);
        totals.add(line("1","2521",null,false),false);
        var row=totals.acceptedRows().getFirst();
        assertThat(row.paid()).isZero();assertThat(row.due()).isZero();
        assertThat(row.paidLines()).isOne();assertThat(row.dueLines()).isOne();
    }
    @Test void negativeDueTotalsStillRespectStoragePrecision() {
        var totals=new TuitionAggregation();
        totals.add(line("1","2520","-999999999999999999",false),false);
        totals.add(line("1","2521","-1",false),false);
        assertThatThrownBy(totals::acceptedRows).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void refusesInvalidCodesPrecisionAndInconsistentStudentCodes() {
        assertThatThrownBy(() -> TuitionAggregation.canonicalSemester("2522")).isInstanceOf(IllegalArgumentException.class);
        var totals = new TuitionAggregation();
        assertThatThrownBy(() -> totals.add(line("1", "2520", "0.00000000001", true), true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> totals.add(line("1", "2520", "1000000000000000000", true), true))
                .isInstanceOf(IllegalArgumentException.class);
        totals.add(line("1", "2520", "999999999999999999", true), true);
        totals.add(line("1", "2520", "1", true), true);
        assertThatThrownBy(totals::rows)
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void signedAdjustmentsMayCancelAnIntermediateSumWithoutLosingPrecision() {
        var totals=new TuitionAggregation();
        totals.add(line("1","2520","999999999999999999",true),true);
        totals.add(line("1","2521","1",true),true);
        totals.add(line("1","2521","-1",true),true);
        assertThat(totals.rows().getFirst().paid()).isEqualByComparingTo("999999999999999999");
    }
}
