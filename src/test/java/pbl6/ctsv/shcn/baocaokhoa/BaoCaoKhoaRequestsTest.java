package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.MucIi;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.assertj.core.api.Assertions.*;

class BaoCaoKhoaRequestsTest {
    final ObjectMapper json=new ObjectMapper();final BaoCaoKhoaRequests requests=new BaoCaoKhoaRequests(new DotRequests(json));
    @Test void BCK01_VAL_01_allSixDraftSectionsAcceptNullBlankAndFreeText() {
        var content=new MucIi("",null,"  ","Ý kiến\nGiữ nguyên câu chữ","📝","");
        assertThat(requests.content(json.valueToTree(content))).isEqualTo(content);
    }
    @ParameterizedTest @ValueSource(strings={"","a b","a\u00a0b","a\nb"})
    void BCK01_VAL_02_facultyCodeMustBeUnambiguous(String code) {
        var r=new MockHttpServletRequest();r.addParameter("maKhoa",code);
        assertThatThrownBy(()->requests.facultyQuery(r)).isInstanceOf(BaoCaoKhoaFailure.class);
    }
    @Test void BCK01_VAL_03_rejectsUnpairedUnicodeAndPreservesValidUnicode() {
        var n=json.valueToTree(MucIi.empty());((com.fasterxml.jackson.databind.node.ObjectNode)n).put("ketLuanChung","\uD800");
        assertThatThrownBy(()->requests.content(n)).isInstanceOf(BaoCaoKhoaFailure.class);
        var r=new MockHttpServletRequest();r.addParameter("maKhoa","CNTT");assertThat(requests.facultyQuery(r)).isEqualTo("CNTT");
    }
    @Test void BCK01_VAL_04_sixKeysRequiredAndNoSeventhKeyAllowed() {
        var n=(com.fasterxml.jackson.databind.node.ObjectNode)json.valueToTree(MucIi.empty());n.remove("ketLuanChung");
        assertThatThrownBy(()->requests.content(n)).isInstanceOf(BaoCaoKhoaFailure.class);
        n.putNull("ketLuanChung");n.put("duocChonGuiCtsv",true);
        assertThatThrownBy(()->requests.content(n)).isInstanceOf(BaoCaoKhoaFailure.class);
    }
}
