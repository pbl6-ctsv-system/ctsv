package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.dotxet.idempotency.YDinhTaoDotXetHasher;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.mapper.DotXetMapper;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Frozen pre-refactor wire bytes/hash namespaces, independent of Java names. No DB. */
class RefactorContractSnapshotTest {
    @Test void wireBytesAndStrongTagStayStable() throws Exception {
        var json=new ObjectMapper();
        var value=new DotXetDtos.ChiTietDotXet("1","21",1,"SYN","draft","3",new HocKyDtos.HocKyDto("2","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,"7",false,"KHONG_LOC",1);
        assertThat(json.writeValueAsString(value)).isEqualTo("{\"id\":\"1\",\"sourceSemesterId\":\"21\",\"number\":1,\"name\":\"SYN\",\"status\":\"draft\",\"createdBy\":\"3\",\"semester\":{\"id\":\"2\",\"academicYear\":\"2025-2026\",\"semesterOrder\":1,\"startDate\":\"2025-09-01\",\"endDate\":null,\"status\":\"draft\"},\"opensAt\":null,\"closedAt\":null,\"tuitionSnapshotAt\":null,\"ruleVersionId\":\"7\",\"applyGraduationEligibility\":false,\"programTypeFilter\":\"KHONG_LOC\",\"inputRevision\":1}");
        assertThat(DotXetMapper.tag(1,HexFormat.of().parseHex("0102030405060708"),value,json)).isEqualTo("\"4oCtGg2AETMegNDolmPEISFhmzEpay0AqgFjv86yAH0\"");
    }
    @Test void threeIntentHashFormatsStayDistinctAndStable(){
        String revision="A".repeat(43);
        assertThat(HexFormat.of().formatHex(YDinhTaoDotXetHasher.bamYDinh03(new DauVaoDotXetValidator.Create(21,revision,new PhamViValidator.Selection("all",List.of()))))).isEqualTo("e5e723863551b2ae11de25c5cc37e21203f805938910a7e9cf776df7b3de0b95");
        assertThat(HexFormat.of().formatHex(YDinhTaoDotXetHasher.bamYDinh04(21,revision,new PhamViValidator.SelectionV2("all",List.of()),7,false,"KHONG_LOC"))).isEqualTo("c4c3a236baaf0d05f67d86c59768b7ba62c8c5520982c7a6bedad43d84014e62");
        assertThat(HexFormat.of().formatHex(YDinhTaoDotXetHasher.bamYDinh05(21,revision,new PhamViValidator.ProgramSelection("all",List.of()),7,false,"KHONG_LOC"))).isEqualTo("0d9e0a7b979c45928f99e9e45324166ce1ba3d2cb3d583f73bdfd54c8ec538f6");
    }
}
