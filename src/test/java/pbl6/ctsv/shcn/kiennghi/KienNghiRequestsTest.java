package pbl6.ctsv.shcn.kiennghi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;
import pbl6.ctsv.shcn.kiennghi.validation.KienNghiRequests;

import static org.junit.jupiter.api.Assertions.*;

class KienNghiRequestsTest {
    private final KienNghiRequests parser = new KienNghiRequests(new DotRequests(new ObjectMapper()));

    @Test
    void listPreservesSearchTextAndAcceptsTheMaximumOffset() {
        var request = new MockHttpServletRequest();
        request.setParameter("page", "1000");
        request.setParameter("size", "100");
        request.setParameter("q", "  " + "a".repeat(198));
        var query = parser.list(request);
        assertEquals(1000, query.page());
        assertEquals(100, query.size());
        assertEquals(request.getParameter("q"), query.q());
        assertNull(query.maKhoa());
        assertNull(query.maDonVi());
    }

    @Test
    void listReportsPaginationThenClassificationThenTextThenCodes() {
        var request = new MockHttpServletRequest();
        request.setParameter("page", "2147483647");
        request.setParameter("trangThaiPhanLoai", "OTHER");
        request.setParameter("loaiBanGhi", "OTHER");
        request.setParameter("q", "a".repeat(201));
        request.setParameter("maKhoa", "A B");
        request.setParameter("maDonVi", "C D");
        for (String field : new String[]{"page", "trangThaiPhanLoai", "loaiBanGhi", "q", "maKhoa", "maDonVi"}) {
            var error = assertThrows(KienNghiFailure.class, () -> parser.list(request));
            assertEquals(400, error.status());
            assertEquals("VALIDATION_FAILED", error.code());
            assertEquals(field, error.field());
            request.removeParameter(field);
        }
    }
}
