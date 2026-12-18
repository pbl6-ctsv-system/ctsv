package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import static org.assertj.core.api.Assertions.*;

class Nctdt08CreateContractTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void createsFromCohortFacultyAndProgrammesWithoutANationalMajor() throws Exception {
        var body = json.readTree("""
            {"name":"Nhóm cùng Khoa","cohortId":"1","facultyId":"3",
             "programmeIds":["6","4"],"semesterId":"5","openingBalance":"-10.123456789012",
             "catalogRevision":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"}
            """);
        var command = NhomCtdtValidator.tao(body);
        assertThat(command.cohortId()).isEqualTo(1);
        assertThat(command.facultyId()).isEqualTo(3);
        assertThat(command.programmeIds()).containsExactly(4L, 6L);
        assertThat(command.openingBalance()).isEqualByComparingTo("-10.123456789012");
    }

    @Test void newCreationDoesNotSilentlyAcceptAnObsoleteNationalMajorField() throws Exception {
        var body = json.readTree("""
            {"name":"Nhóm","cohortId":"1","facultyId":"3","nationalMajorId":"2",
             "programmeIds":["4"],"semesterId":"5","openingBalance":"0",
             "catalogRevision":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"}
            """);
        assertThatThrownBy(() -> NhomCtdtValidator.tao(body)).hasMessage("VALIDATION_ERROR");
    }
}
