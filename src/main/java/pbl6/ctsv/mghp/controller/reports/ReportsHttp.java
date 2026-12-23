package pbl6.ctsv.mghp.controller.reports;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;

public final class ReportsHttp {

    private ReportsHttp() {
    }

    public static int number(HttpServletRequest r, String k, int defaultValue, int min, int max) {
        String v = r.getParameter(k);
        if (v == null)
            return defaultValue;
        try {
            if (!v.matches("0|[1-9][0-9]*"))
                throw new NumberFormatException();
            int n = Integer.parseInt(v);
            if (n < min || n > max)
                throw new NumberFormatException();
            return n;
        }
        catch (NumberFormatException ex) {
            throw ReportsProblem.invalid(k);
        }
    }

    public static ResponseEntity<?> ok(Object value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }

}
