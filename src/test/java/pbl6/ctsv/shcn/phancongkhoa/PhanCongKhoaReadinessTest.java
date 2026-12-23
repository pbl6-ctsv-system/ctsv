package pbl6.ctsv.shcn.phancongkhoa;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.foundation.*;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.PageQuery;
import static org.assertj.core.api.Assertions.*;

/** Component readiness gate: absent staff mapping must fail before any JDBC source query. */
class PhanCongKhoaReadinessTest {
    @Test void ownerApprovedMappingDefaultsToMaCb(){
        var config=new PhanCongKhoaSettings(Set.of(),Set.of(),null,false,null);
        assertThat(config.staffCodeColumn()).isEqualTo(PhanCongKhoaSettings.StaffCodeColumn.MA_CB);
    }
    @Test void alternativeTeacherCodeCannotOverrideOwnerApprovedMapping(){
        var config=new PhanCongKhoaSettings(Set.of("READ"),Set.of("PREPARE"),"SIS",true,
            PhanCongKhoaSettings.StaffCodeColumn.MA_GV);
        var adapter=new JdbcPhanCongKhoaFoundation(new JdbcTemplate(),config,org.mockito.Mockito.mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class));
        assertThatThrownBy(()->adapter.giangVien(new PhanCongKhoaFoundationPort.Khoa(1,"001","Synthetic",true,true,true),new PageQuery(0,25,0,"")))
            .isInstanceOfSatisfying(PhanCongKhoaFailure.class,e->assertThat(e.status()).isEqualTo(503));
    }
    @Test void unverifiedStaffMappingDoesNotGuessMaCb(){
        var config=new PhanCongKhoaSettings(Set.of("READ"),Set.of("PREPARE"),"SIS",false,
            PhanCongKhoaSettings.StaffCodeColumn.MA_CB);
        var adapter=new JdbcPhanCongKhoaFoundation(new JdbcTemplate(),config,org.mockito.Mockito.mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class));
        assertThatThrownBy(()->adapter.giangVien(new PhanCongKhoaFoundationPort.Khoa(1,"001","Synthetic",true,true,true),new PageQuery(0,25,0,"")))
            .isInstanceOfSatisfying(PhanCongKhoaFailure.class,e->{assertThat(e.status()).isEqualTo(503);assertThat(e.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");});
    }
}
