package pbl6.ctsv.hocbong.kkht.snapshot;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.HocPhiRequestReader;
import static org.assertj.core.api.Assertions.*;

class HocPhiRequestReaderTest {
    final HocPhiRequestReader reader=new HocPhiRequestReader(new ObjectMapper());
    MockHttpServletRequest request(String body){var r=new MockHttpServletRequest();r.setContentType("application/json;charset=UTF-8");r.setContent(body.getBytes(StandardCharsets.UTF_8));return r;}
    @Test void parsesOnlyExplicitIdentifiersAndOptionalBytesAndPage(){
        var r=reader.read(request("{\"academicSnapshotId\":\"9007199254740993\",\"file\":\"AQID\",\"page\":1,\"size\":10}"),false);
        assertThat(r.academicSnapshotId()).isEqualTo(9007199254740993L);assertThat(r.file()).containsExactly(1,2,3);assertThat(r.page()).containsExactly(1,10);
    }
    @Test void rejectsCanonicalRowsUnknownDuplicateTrailingInvalidBase64AndPage(){
        for(String json:new String[]{"{\"academicSnapshotId\":\"1\",\"rows\":[]}","{\"academicSnapshotId\":\"1\",\"academicSnapshotId\":\"2\"}","{\"academicSnapshotId\":\"1\"} {}","{\"academicSnapshotId\":\"1\",\"file\":\"***\"}","{\"academicSnapshotId\":\"1\",\"size\":101}"})assertThatThrownBy(()->reader.read(request(json),false)).isInstanceOf(HocBongFailure.class);
    }
    @Test void confirmationNeedsPreviewRevisionAndDoesNotAcceptPaging(){
        assertThatThrownBy(()->reader.read(request("{\"academicSnapshotId\":\"1\"}"),true)).isInstanceOf(HocBongFailure.class);
        var r=reader.read(request("{\"academicSnapshotId\":\"1\",\"previewRevision\":\""+"A".repeat(43)+"\"}"),true);assertThat(r.file()).isNull();
        assertThatThrownBy(()->reader.read(request("{\"academicSnapshotId\":\"1\",\"previewRevision\":\""+"A".repeat(43)+"\",\"page\":0}"),true)).isInstanceOf(HocBongFailure.class);
    }
    @Test void endpointLimitAndEncodingAreCheckedWithoutExpandingInput(){
        var r=request("{}");r.setContent(new byte[12*1024*1024+1]);assertThatThrownBy(()->reader.read(r,false)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(413));
        var encoded=request("{}");encoded.addHeader("Content-Encoding","gzip");assertThatThrownBy(()->reader.read(encoded,false)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(415));
    }
}
