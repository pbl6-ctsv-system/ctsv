package pbl6.ctsv.hocbong.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class ConfiguredGroupMediaTest {
    @Test void preservesTheRequestedSupportedRepresentation() {
        for (var media : new String[]{ConfiguredGroupMedia.CURRENT, ConfiguredGroupMedia.LEGACY}) {
            var request = new MockHttpServletRequest();request.addHeader("Accept",media);
            ConfiguredGroupMedia.require(request);
            assertThat(ConfiguredGroupMedia.requested(request)).isTrue();
            assertThat(ConfiguredGroupMedia.responseType(request).toString()).isEqualTo(media);
        }
    }
    @Test void rejectsAmbiguousOrUnversionedHeaders() {
        for (var value : new String[]{"*/*","application/json",ConfiguredGroupMedia.CURRENT+", */*"}) {
            var request = new MockHttpServletRequest();request.addHeader("Accept",value);
            assertThatThrownBy(() -> ConfiguredGroupMedia.require(request)).hasMessage("VALIDATION_ERROR");
        }
        var request = new MockHttpServletRequest();request.addHeader("Accept",ConfiguredGroupMedia.CURRENT);request.addHeader("Accept",ConfiguredGroupMedia.CURRENT);
        assertThatThrownBy(() -> ConfiguredGroupMedia.require(request)).hasMessage("VALIDATION_ERROR");
    }
}
